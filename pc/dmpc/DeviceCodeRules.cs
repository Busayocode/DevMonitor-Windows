namespace DevMonitor.Windows;

/// <summary>Normalization rules for device identifiers only. Partner codes use uppercase-only handling.</summary>
public static class DeviceCodeRules
{
    public static string Normalize(string? value)
    {
        var clean = (value ?? string.Empty).Trim().ToUpperInvariant();
        var match = System.Text.RegularExpressions.Regex.Match(
            clean, @"^(GLO-[A-Z]{2})-(?:.+)-([A-Z0-9]{4})$");
        return match.Success ? $"{match.Groups[1].Value}-{match.Groups[2].Value}" : clean;
    }

    public static string NormalizePartnerCode(string? value) => (value ?? string.Empty).Trim().ToUpperInvariant();
}
