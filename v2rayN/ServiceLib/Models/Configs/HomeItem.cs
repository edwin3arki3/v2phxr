namespace ServiceLib.Models.Configs;

/// <summary>
/// v2pher: what the Home screen's switch turns on: the system proxy, TUN mode, or both.
/// </summary>
[Serializable]
public class HomeItem
{
    public bool UseSystemProxy { get; set; } = true;
    public bool UseTun { get; set; }

    /// <summary>Which of the one-time default changes this settings file has had. See ConfigTextHandler.</summary>
    public int DefaultsVersion { get; set; }

    /// <summary>Set before v2pher restarts itself as administrator for TUN: connect once it is back, then clear.</summary>
    public bool ConnectOnStart { get; set; }

    /// <summary>The account this copy is signed in with: its name, and the key the service gave for it.</summary>
    public string? AccountUser { get; set; }

    public string? AccountToken { get; set; }

    /// <summary>The oldest version the service still lets in, as last heard, so that it holds without a connection too.</summary>
    public string? RequiredVersion { get; set; }

    public string? DownloadUrl { get; set; }
}
