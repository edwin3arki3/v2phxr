namespace ServiceLib.Services.CoreConfig;

/// <summary>
/// v2pher: turns the excluded-apps list into three process lists, by the mode each app is excluded in.
/// The cores then get one "process -> direct" rule per list, limited to the matching inbounds.
/// </summary>
public static class ExcludedAppsRuleBuilder
{
    public const string TunInboundTag = "tun";

    /// <summary>Tags of the local proxy listeners (the ones the Windows system proxy points at).</summary>
    public static List<string> ProxyInboundTags =>
    [
        EInboundProtocol.socks.ToString(),
        EInboundProtocol.socks2.ToString(),
        EInboundProtocol.socks3.ToString(),
    ];

    public sealed record ProcessLists(List<string> Both, List<string> ProxyOnly, List<string> TunOnly)
    {
        public bool IsEmpty => Both.Count == 0 && ProxyOnly.Count == 0 && TunOnly.Count == 0;
    }

    public static ProcessLists Build(ExcludedAppsItem? item)
    {
        var both = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var proxyOnly = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var tunOnly = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        if (item is { Enabled: true, Apps.Count: > 0 })
        {
            foreach (var app in item.Apps)
            {
                if (!app.Enabled || app.Process.IsNullOrEmpty())
                {
                    continue;
                }
                var process = Utils.GetExeName(System.IO.Path.GetFileName(app.Process.Trim()));
                if (process.IsNullOrEmpty())
                {
                    continue;
                }
                if (app.InProxyMode && app.InTunMode)
                {
                    both.Add(process);
                }
                else if (app.InProxyMode)
                {
                    proxyOnly.Add(process);
                }
                else if (app.InTunMode)
                {
                    tunOnly.Add(process);
                }
            }
        }

        // An app listed twice with different modes ends up excluded in both.
        foreach (var p in proxyOnly.Intersect(tunOnly, StringComparer.OrdinalIgnoreCase).ToList())
        {
            both.Add(p);
        }
        proxyOnly.ExceptWith(both);
        tunOnly.ExceptWith(both);

        return new ProcessLists([.. both], [.. proxyOnly], [.. tunOnly]);
    }
}
