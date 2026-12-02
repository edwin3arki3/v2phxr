namespace ServiceLib.Models.Configs;

/// <summary>
/// v2pher: apps whose traffic leaves directly, without the proxy or the tunnel.
/// </summary>
[Serializable]
public class ExcludedAppsItem
{
    // v2pher: off until the user turns it on; a fresh install excludes nothing
    public bool Enabled { get; set; }
    public List<ExcludedApp> Apps { get; set; } = [];
}

[Serializable]
public class ExcludedApp
{
    /// <summary>Display name, e.g. "Google Chrome".</summary>
    public string Name { get; set; }

    /// <summary>Executable file name, e.g. "chrome.exe". This is what the cores match on.</summary>
    public string Process { get; set; }

    /// <summary>Full path of the executable when known. Only used to show the icon.</summary>
    public string? Path { get; set; }

    public bool Enabled { get; set; } = true;

    /// <summary>Exclude when the app reaches us through the system proxy port.</summary>
    public bool InProxyMode { get; set; } = true;

    /// <summary>Exclude when the app's traffic is captured by the TUN adapter.</summary>
    public bool InTunMode { get; set; } = true;
}
