using System.Net;
using System.Net.Http;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;

namespace DevMonitor.Windows;

/// <summary>
/// Supplies a short-lived Firebase ID token for one controller request.
/// Implementations must refresh tokens as needed and must never persist or log them.
/// </summary>
public interface IGatewayAccessTokenProvider
{
    Task<string> GetFirebaseIdTokenAsync(CancellationToken cancellationToken = default);
}

/// <summary>
/// Authenticated DevMonitor Gateway controller client for the Windows edition.
/// This class contains no SMS APIs and never stores user or Gateway credentials.
/// Tenant/device authorization remains enforced by the controller.
/// </summary>
public sealed class GatewayControllerClient : IDisposable
{
    private static readonly JsonSerializerOptions JsonOptions = new(JsonSerializerDefaults.Web);
    private readonly HttpClient _http;
    private readonly bool _ownsHttp;
    private readonly Uri _baseUri;
    private readonly IGatewayAccessTokenProvider _tokens;

    public GatewayControllerClient(
        string controllerBaseUrl,
        IGatewayAccessTokenProvider tokens,
        HttpClient? httpClient = null)
    {
        ArgumentNullException.ThrowIfNull(tokens);
        if (!Uri.TryCreate(controllerBaseUrl?.Trim(), UriKind.Absolute, out var uri) ||
            uri.Scheme != Uri.UriSchemeHttps ||
            !string.IsNullOrEmpty(uri.UserInfo) ||
            !string.IsNullOrEmpty(uri.Fragment) ||
            !string.IsNullOrEmpty(uri.Query))
            throw new ArgumentException("Gateway controller must be a valid HTTPS base URL without embedded credentials, query or fragment.", nameof(controllerBaseUrl));

        _baseUri = new Uri(uri.AbsoluteUri.TrimEnd('/') + "/", UriKind.Absolute);
        _tokens = tokens;
        _ownsHttp = httpClient is null;
        _http = httpClient ?? new HttpClient(new HttpClientHandler { AllowAutoRedirect = false })
        {
            Timeout = TimeSpan.FromSeconds(20)
        };
    }

    public Task<JsonDocument> ListPersonalGatewaysAsync(CancellationToken ct = default) =>
        SendAsync(HttpMethod.Get, "v1/client/gateways", null, null, ct);

    public Task<JsonDocument> ListTenantsAsync(CancellationToken ct = default) =>
        SendAsync(HttpMethod.Get, "v1/client/tenants", null, null, ct);

    public Task<JsonDocument> CreateTenantAsync(string displayName, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(displayName) || displayName.Trim().Length > 80)
            throw new ArgumentException("Tenant name must contain 1–80 characters.", nameof(displayName));
        return SendAsync(HttpMethod.Post, "v1/client/tenants",
            new { display_name = displayName.Trim() }, null, ct);
    }

    public Task<JsonDocument> ListTenantGatewaysAsync(string tenantId, CancellationToken ct = default) =>
        SendAsync(HttpMethod.Get, $"v1/client/tenants/{Segment(tenantId)}/gateways", null, null, ct);

    public Task<JsonDocument> SetGatewayPoolParticipationAsync(
        string gatewayId, bool acceptPoolJobs, CancellationToken ct = default) =>
        SendAsync(HttpMethod.Patch, $"v1/client/gateways/{Segment(gatewayId)}/pool-participation",
            new { accept_pool_jobs = acceptPoolJobs }, null, ct);

    public Task<JsonDocument> ListAuthorizedDevicesAsync(string tenantId, CancellationToken ct = default) =>
        SendAsync(HttpMethod.Get, $"v1/client/tenants/{Segment(tenantId)}/devices", null, null, ct);

    public Task<JsonDocument> GrantDevicesAsync(
        string tenantId, IReadOnlyCollection<string> deviceIds, CancellationToken ct = default)
    {
        ArgumentNullException.ThrowIfNull(deviceIds);
        if (deviceIds.Count is < 1 or > 500 ||
            deviceIds.Any(x => string.IsNullOrWhiteSpace(x) || x.Length > 128) ||
            deviceIds.Distinct(StringComparer.Ordinal).Count() != deviceIds.Count)
            throw new ArgumentException("Supply 1–500 unique, non-empty device IDs (maximum 128 characters each).", nameof(deviceIds));
        return SendAsync(HttpMethod.Post, $"v1/client/tenants/{Segment(tenantId)}/devices",
            new { devices = deviceIds }, null, ct);
    }

    public Task<JsonDocument> CreateCheckBatchAsync(
        string tenantId,
        IReadOnlyCollection<GatewayDeviceRequest> devices,
        IReadOnlyCollection<string>? gatewayIds,
        string idempotencyKey,
        string appVersion,
        CancellationToken ct = default)
    {
        ArgumentNullException.ThrowIfNull(devices);
        gatewayIds ??= Array.Empty<string>();
        if (devices.Count is < 1 or > 100 ||
            devices.Any(x => string.IsNullOrWhiteSpace(x.DeviceId) || x.DeviceId.Length > 128 ||
                             string.IsNullOrWhiteSpace(x.QueryProfile) || x.QueryProfile.Length > 64) ||
            devices.Select(x => x.DeviceId).Distinct(StringComparer.Ordinal).Count() != devices.Count)
            throw new ArgumentException("A batch must contain 1–100 unique devices with valid query profiles.", nameof(devices));
        if (gatewayIds.Count > 10 || gatewayIds.Distinct(StringComparer.Ordinal).Count() != gatewayIds.Count)
            throw new ArgumentException("At most 10 unique Gateway IDs may be selected.", nameof(gatewayIds));
        if (string.IsNullOrWhiteSpace(idempotencyKey) || idempotencyKey.Length is < 12 or > 128)
            throw new ArgumentException("Idempotency key must contain 12–128 characters.", nameof(idempotencyKey));
        if (string.IsNullOrWhiteSpace(appVersion) || appVersion.Length > 40)
            throw new ArgumentException("App version must contain 1–40 characters.", nameof(appVersion));

        var body = new Dictionary<string, object?>
        {
            ["tenant_id"] = Guid.Parse(tenantId).ToString(),
            ["devices"] = devices.Select(x => new { device_id = x.DeviceId, query_profile = x.QueryProfile }).ToArray(),
            ["app_version"] = appVersion
        };
        if (gatewayIds.Count > 0)
            body["gateway_ids"] = gatewayIds.Select(x => Guid.Parse(x).ToString()).ToArray();

        return SendAsync(HttpMethod.Post, "v1/client/check-batches", body, idempotencyKey, ct);
    }

    public Task<JsonDocument> GetCheckBatchAsync(
        string batchId, string tenantId, bool includeQueue = false, CancellationToken ct = default)
    {
        var path = $"v1/client/check-batches/{Segment(batchId)}" + (includeQueue ? "/queue" : "");
        return SendAsync(HttpMethod.Get, path, null, null, ct,
            new Dictionary<string, string> { ["tenant_id"] = Guid.Parse(tenantId).ToString() });
    }

    public Task<JsonDocument> CancelCheckBatchAsync(
        string batchId, string tenantId, string reason, CancellationToken ct = default)
    {
        if (reason?.Length > 240) throw new ArgumentException("Cancellation reason is too long.", nameof(reason));
        return SendAsync(HttpMethod.Post,
            $"v1/client/check-batches/{Segment(batchId)}/cancel",
            new { reason = reason ?? "" }, null, ct,
            new Dictionary<string, string> { ["tenant_id"] = Guid.Parse(tenantId).ToString() });
    }

    public Task<JsonDocument> GetLatestDeviceResultAsync(
        string tenantId, string deviceId, CancellationToken ct = default) =>
        SendAsync(HttpMethod.Get, $"v1/client/devices/{Segment(deviceId)}/latest", null, null, ct,
            new Dictionary<string, string> { ["tenant_id"] = Guid.Parse(tenantId).ToString() });

    public Task<JsonDocument> GetDeviceHistoryAsync(
        string tenantId, string deviceId, DateOnly from, DateOnly to, CancellationToken ct = default)
    {
        if (to < from) throw new ArgumentException("History end date must not precede its start date.");
        return SendAsync(HttpMethod.Get, $"v1/client/devices/{Segment(deviceId)}/history", null, null, ct,
            new Dictionary<string, string>
            {
                ["tenant_id"] = Guid.Parse(tenantId).ToString(),
                ["from"] = from.ToString("yyyy-MM-dd"),
                ["to"] = to.ToString("yyyy-MM-dd")
            });
    }

    private async Task<JsonDocument> SendAsync(
        HttpMethod method, string path, object? body, string? idempotencyKey,
        CancellationToken ct, IReadOnlyDictionary<string, string>? query = null)
    {
        var token = await _tokens.GetFirebaseIdTokenAsync(ct).ConfigureAwait(false);
        if (string.IsNullOrWhiteSpace(token))
            throw new InvalidOperationException("Sign in to the DevMonitor account before using Gateway services.");

        var builder = new UriBuilder(new Uri(_baseUri, path));
        if (query is { Count: > 0 })
            builder.Query = string.Join("&", query.Select(x =>
                $"{Uri.EscapeDataString(x.Key)}={Uri.EscapeDataString(x.Value)}"));

        using var request = new HttpRequestMessage(method, builder.Uri);
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        request.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue("application/json"));
        if (!string.IsNullOrWhiteSpace(idempotencyKey))
            request.Headers.TryAddWithoutValidation("Idempotency-Key", idempotencyKey);
        if (body is not null)
            request.Content = new StringContent(JsonSerializer.Serialize(body, JsonOptions), Encoding.UTF8, "application/json");

        using var response = await _http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
        var payload = await response.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
        if (response.StatusCode is >= HttpStatusCode.MovedPermanently and <= HttpStatusCode.TemporaryRedirect ||
            response.StatusCode == HttpStatusCode.PermanentRedirect)
            throw new HttpRequestException("Gateway controller redirected the request. Redirects are blocked to protect the Firebase bearer token.");

        if (!response.IsSuccessStatusCode)
        {
            var detail = TryReadError(payload);
            throw new HttpRequestException(
                $"Gateway controller returned HTTP {(int)response.StatusCode}" +
                (string.IsNullOrWhiteSpace(detail) ? "." : $": {detail}"),
                null, response.StatusCode);
        }

        return string.IsNullOrWhiteSpace(payload)
            ? JsonDocument.Parse("{}")
            : JsonDocument.Parse(payload);
    }

    private static string Segment(string value)
    {
        if (string.IsNullOrWhiteSpace(value) || value.Length > 256)
            throw new ArgumentException("A required controller path value is invalid.");
        if (value.Contains('/') || value.Contains('\\'))
            throw new ArgumentException("Controller path values cannot contain path separators.");
        return Uri.EscapeDataString(value);
    }

    private static string? TryReadError(string payload)
    {
        try
        {
            using var document = JsonDocument.Parse(payload);
            return document.RootElement.TryGetProperty("error", out var error)
                ? error.GetString()?.Trim()
                : null;
        }
        catch (JsonException) { return null; }
    }

    public void Dispose()
    {
        if (_ownsHttp) _http.Dispose();
    }
}

public sealed record GatewayDeviceRequest(string DeviceId, string QueryProfile);
