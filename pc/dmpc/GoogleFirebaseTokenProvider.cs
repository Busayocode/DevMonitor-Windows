using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace DevMonitor.Windows;

/// <summary>
/// Google Desktop OAuth (loopback + PKCE) followed by Firebase Auth's Google
/// federated sign-in. Only the Firebase refresh token is persisted, encrypted
/// with Windows DPAPI for the current Windows user.
/// </summary>
public sealed class GoogleFirebaseTokenProvider : IGatewayAccessTokenProvider
{
    private const string FirebaseApiKey = "AIzaSyBqnnXrXuIj5JJBNvQqReLWMfbCtCli7Rw";
    private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("DevMonitor.PC.Gateway.FirebaseRefreshToken.v1");
    private static readonly HttpClient Http = new(new HttpClientHandler { AllowAutoRedirect = false })
    {
        Timeout = TimeSpan.FromSeconds(25)
    };

    private readonly DevMonitorDb _db;
    private readonly string _googleDesktopClientId;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private string? _idToken;
    private DateTimeOffset _idTokenExpiresAt;

    public GoogleFirebaseTokenProvider(DevMonitorDb db, string googleDesktopClientId)
    {
        _db = db ?? throw new ArgumentNullException(nameof(db));
        _googleDesktopClientId = googleDesktopClientId?.Trim() ?? "";
        if (!_googleDesktopClientId.EndsWith(".apps.googleusercontent.com", StringComparison.Ordinal))
            throw new ArgumentException("Enter a Google OAuth client ID created for a Desktop app.", nameof(googleDesktopClientId));
    }

    public bool HasSavedSession => !string.IsNullOrWhiteSpace(_db.GetSetting("gateway_firebase_refresh_token_dpapi"));

    public async Task SignInAsync(CancellationToken cancellationToken = default)
    {
        var verifier = Base64Url(RandomNumberGenerator.GetBytes(32));
        var challenge = Base64Url(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)));
        var state = Base64Url(RandomNumberGenerator.GetBytes(24));

        using var listener = new TcpListener(System.Net.IPAddress.Loopback, 0);
        listener.Start();
        var port = ((System.Net.IPEndPoint)listener.LocalEndpoint).Port;
        var redirectUri = $"http://127.0.0.1:{port}/";
        var authUrl = new Uri("https://accounts.google.com/o/oauth2/v2/auth?" + Form(new Dictionary<string, string>
        {
            ["client_id"] = _googleDesktopClientId,
            ["redirect_uri"] = redirectUri,
            ["response_type"] = "code",
            ["scope"] = "openid email profile",
            ["code_challenge"] = challenge,
            ["code_challenge_method"] = "S256",
            ["state"] = state,
            ["access_type"] = "offline",
            ["prompt"] = "select_account"
        }));

        Process.Start(new ProcessStartInfo { FileName = authUrl.ToString(), UseShellExecute = true });
        var callback = await WaitForLoopbackCallbackAsync(listener, port, cancellationToken).ConfigureAwait(false);
        if (!string.Equals(callback.State, state, StringComparison.Ordinal))
            throw new InvalidOperationException("Google sign-in state validation failed. No account token was accepted.");
        if (!string.IsNullOrWhiteSpace(callback.Error))
            throw new InvalidOperationException("Google sign-in was not completed: " + callback.Error);
        if (string.IsNullOrWhiteSpace(callback.Code))
            throw new InvalidOperationException("Google did not return an authorization code.");

        using var tokenResponse = await Http.PostAsync(
            "https://oauth2.googleapis.com/token",
            new FormUrlEncodedContent(new Dictionary<string, string>
            {
                ["client_id"] = _googleDesktopClientId,
                ["code"] = callback.Code,
                ["code_verifier"] = verifier,
                ["grant_type"] = "authorization_code",
                ["redirect_uri"] = redirectUri
            }), cancellationToken).ConfigureAwait(false);
        var googlePayload = await tokenResponse.Content.ReadAsStringAsync(cancellationToken).ConfigureAwait(false);
        if (!tokenResponse.IsSuccessStatusCode)
            throw new InvalidOperationException("Google token exchange failed: " + SafeError(googlePayload));
        using var googleJson = JsonDocument.Parse(googlePayload);
        var googleIdToken = Required(googleJson.RootElement, "id_token");

        using var firebaseResponse = await Http.PostAsync(
            $"https://identitytoolkit.googleapis.com/v1/accounts:signInWithIdp?key={FirebaseApiKey}",
            new FormUrlEncodedContent(new Dictionary<string, string>
            {
                ["postBody"] = "id_token=" + Uri.EscapeDataString(googleIdToken) + "&providerId=google.com",
                ["requestUri"] = redirectUri,
                ["returnIdpCredential"] = "true",
                ["returnSecureToken"] = "true"
            }), cancellationToken).ConfigureAwait(false);
        var firebasePayload = await firebaseResponse.Content.ReadAsStringAsync(cancellationToken).ConfigureAwait(false);
        if (!firebaseResponse.IsSuccessStatusCode)
            throw new InvalidOperationException("Firebase Google sign-in failed: " + SafeError(firebasePayload));
        using var firebaseJson = JsonDocument.Parse(firebasePayload);
        var refreshToken = Required(firebaseJson.RootElement, "refreshToken");
        var idToken = Required(firebaseJson.RootElement, "idToken");
        var expiresIn = ParseExpires(firebaseJson.RootElement);
        SaveRefreshToken(refreshToken);
        _idToken = idToken;
        _idTokenExpiresAt = DateTimeOffset.UtcNow.AddSeconds(expiresIn);
    }

    public async Task<string> GetFirebaseIdTokenAsync(CancellationToken cancellationToken = default)
    {
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (!string.IsNullOrWhiteSpace(_idToken) && _idTokenExpiresAt > DateTimeOffset.UtcNow.AddMinutes(1))
                return _idToken;

            var refreshToken = LoadRefreshToken();
            if (string.IsNullOrWhiteSpace(refreshToken))
                throw new InvalidOperationException("Connect your Google account to DevMonitor before using Gateway services.");

            using var response = await Http.PostAsync(
                $"https://securetoken.googleapis.com/v1/token?key={FirebaseApiKey}",
                new FormUrlEncodedContent(new Dictionary<string, string>
                {
                    ["grant_type"] = "refresh_token",
                    ["refresh_token"] = refreshToken
                }), cancellationToken).ConfigureAwait(false);
            var payload = await response.Content.ReadAsStringAsync(cancellationToken).ConfigureAwait(false);
            if (!response.IsSuccessStatusCode)
            {
                _idToken = null;
                throw new InvalidOperationException("Firebase session refresh failed. Sign in again. " + SafeError(payload));
            }

            using var json = JsonDocument.Parse(payload);
            _idToken = Required(json.RootElement, "id_token");
            var rotatedRefresh = Optional(json.RootElement, "refresh_token");
            if (!string.IsNullOrWhiteSpace(rotatedRefresh)) SaveRefreshToken(rotatedRefresh);
            _idTokenExpiresAt = DateTimeOffset.UtcNow.AddSeconds(ParseExpires(json.RootElement));
            return _idToken;
        }
        finally { _gate.Release(); }
    }

    public void SignOut()
    {
        _idToken = null;
        _idTokenExpiresAt = DateTimeOffset.MinValue;
        _db.SetSetting("gateway_firebase_refresh_token_dpapi", "");
    }

    private void SaveRefreshToken(string token)
    {
        var encrypted = ProtectedData.Protect(Encoding.UTF8.GetBytes(token), Entropy, DataProtectionScope.CurrentUser);
        _db.SetSetting("gateway_firebase_refresh_token_dpapi", Convert.ToBase64String(encrypted));
    }

    private string? LoadRefreshToken()
    {
        var stored = _db.GetSetting("gateway_firebase_refresh_token_dpapi");
        if (string.IsNullOrWhiteSpace(stored)) return null;
        try
        {
            var plain = ProtectedData.Unprotect(Convert.FromBase64String(stored), Entropy, DataProtectionScope.CurrentUser);
            return Encoding.UTF8.GetString(plain);
        }
        catch (CryptographicException)
        {
            _db.SetSetting("gateway_firebase_refresh_token_dpapi", "");
            throw new InvalidOperationException("The saved Google session cannot be unlocked for this Windows account. Sign in again.");
        }
        catch (FormatException)
        {
            _db.SetSetting("gateway_firebase_refresh_token_dpapi", "");
            return null;
        }
    }

    private static async Task<(string? Code, string? State, string? Error)> WaitForLoopbackCallbackAsync(
        TcpListener listener, int port, CancellationToken ct)
    {
        using var client = await listener.AcceptTcpClientAsync(ct).ConfigureAwait(false);
        await using var stream = client.GetStream();
        using var reader = new StreamReader(stream, Encoding.ASCII, false, 1024, leaveOpen: true);
        var requestLine = await reader.ReadLineAsync(ct).ConfigureAwait(false);
        string? line;
        do { line = await reader.ReadLineAsync(ct).ConfigureAwait(false); } while (!string.IsNullOrEmpty(line));
        if (string.IsNullOrWhiteSpace(requestLine))
            throw new InvalidOperationException("Google sign-in returned an empty browser callback.");

        var parts = requestLine.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries);
        if (parts.Length < 2 || !parts[1].StartsWith("/", StringComparison.Ordinal))
            throw new InvalidOperationException("Google sign-in callback was malformed.");
        var callback = new Uri($"http://127.0.0.1:{port}{parts[1]}");
        var query = ParseQuery(callback.Query);
        var html = "<!doctype html><html><head><meta charset=\"utf-8\"><title>DevMonitor sign-in</title></head><body style=\"font-family:Segoe UI,sans-serif;background:#f4f7fb;padding:48px\"><h2>DevMonitor sign-in received</h2><p>You can close this tab and return to DevMonitor.</p></body></html>";
        var bytes = Encoding.UTF8.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\nContent-Length: " + Encoding.UTF8.GetByteCount(html) + "\r\n\r\n" + html);
        await stream.WriteAsync(bytes, ct).ConfigureAwait(false);
        return (query.GetValueOrDefault("code"), query.GetValueOrDefault("state"), query.GetValueOrDefault("error"));
    }

    private static Dictionary<string, string> ParseQuery(string query)
    {
        var result = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var item in query.TrimStart('?').Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            var pair = item.Split('=', 2);
            var key = Uri.UnescapeDataString(pair[0].Replace('+', ' '));
            var value = pair.Length > 1 ? Uri.UnescapeDataString(pair[1].Replace('+', ' ')) : "";
            result[key] = value;
        }
        return result;
    }

    private static string Form(IReadOnlyDictionary<string, string> values) =>
        string.Join("&", values.Select(x => Uri.EscapeDataString(x.Key) + "=" + Uri.EscapeDataString(x.Value)));

    private static string Base64Url(byte[] bytes) =>
        Convert.ToBase64String(bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_');

    private static string Required(JsonElement root, string key) =>
        Optional(root, key) is { Length: > 0 } value
            ? value
            : throw new InvalidOperationException("Authentication response did not contain " + key + ".");

    private static string? Optional(JsonElement root, string key) =>
        root.TryGetProperty(key, out var value) && value.ValueKind == JsonValueKind.String ? value.GetString() : null;

    private static int ParseExpires(JsonElement root) =>
        int.TryParse(Optional(root, "expiresIn"), out var seconds) ? Math.Clamp(seconds, 60, 3600) : 3600;

    private static string SafeError(string payload)
    {
        try
        {
            using var doc = JsonDocument.Parse(payload);
            if (doc.RootElement.TryGetProperty("error", out var error))
            {
                if (error.ValueKind == JsonValueKind.Object && error.TryGetProperty("message", out var message))
                    return message.GetString() ?? "Authentication service rejected the request.";
                return error.GetString() ?? "Authentication service rejected the request.";
            }
        }
        catch (JsonException) { }
        return "Authentication service rejected the request.";
    }
}
