namespace ServiceLib.Manager;

/// <summary>
/// v2pher: DNS tunnels (MasterDNS, DNSTT) are programs of their own. Each carries traffic inside DNS queries and opens
/// a port on this computer; the profile that uses one is an ordinary SOCKS or SSH server at that port, so the cores
/// need to know nothing about DNS tunnels, and such a profile works alone, in a proxy chain or in a group. This class
/// starts the program of every tunnel profile the configuration about to run uses, and stops them with the cores.
/// </summary>
public class TunnelHelperManager
{
    public const string MasterDns = "masterdns";
    public const string Dnstt = "dnstt";

    private static readonly Lazy<TunnelHelperManager> _instance = new(() => new());
    public static TunnelHelperManager Instance => _instance.Value;

    private const string _tag = "TunnelHelper";
    private readonly Dictionary<string, ProcessService> _running = new();

    /// <summary>Where the programs' own output goes: the Logs page.</summary>
    public Func<bool, string, Task>? Relay { get; set; }

    public static bool IsTunnel(ProfileItem? item)
    {
        return item != null && !item.GetProtocolExtra().TunnelKind.IsNullOrEmpty();
    }

    public static string NameOf(string? kind)
    {
        return kind == MasterDns ? "MasterDNS" : (kind == Dnstt ? "DNSTT" : "DNS tunnel");
    }

    /// <summary>The folder the tunnel's program ships in, beside the cores.</summary>
    public static string FolderOf(string kind)
    {
        return Path.Combine(Utils.StartupPath(), "bin", kind);
    }

    /// <summary>The tunnel's client program, or null when the download does not have it.</summary>
    public static string? FindProgram(string kind)
    {
        try
        {
            var folder = FolderOf(kind);
            if (!Directory.Exists(folder))
            {
                return null;
            }
            var files = Directory.GetFiles(folder);
            bool IsProgram(string file)
            {
                var name = Path.GetFileName(file);
                if (Utils.IsWindows())
                {
                    return name.EndsWith(".exe", StringComparison.OrdinalIgnoreCase);
                }
                // Elsewhere the program is the file that is neither a settings file nor a text. Its name can carry
                // dots of its own (a version), so the extension says nothing.
                string[] notPrograms = [".toml", ".txt", ".md", ".html", ".json", ".log", ".simple"];
                return !notPrograms.Any(end => name.EndsWith(end, StringComparison.OrdinalIgnoreCase))
                    && !name.StartsWith("LICENSE", StringComparison.OrdinalIgnoreCase)
                    && !name.StartsWith("NOTICE", StringComparison.OrdinalIgnoreCase)
                    && !name.StartsWith("COPYING", StringComparison.OrdinalIgnoreCase)
                    && !name.StartsWith('.');
            }
            return files.Where(IsProgram)
                .OrderByDescending(f => Path.GetFileName(f).Contains("client", StringComparison.OrdinalIgnoreCase))
                .FirstOrDefault();
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
            return null;
        }
    }

    /// <summary>
    /// Stops what runs, then starts the program of every tunnel profile among the given ones. Returns null when all
    /// started, or what to tell the user about the first that did not.
    /// </summary>
    public async Task<string?> StartForAsync(IEnumerable<ProfileItem?> nodes)
    {
        await StopAllAsync();
        var seen = new HashSet<string>();
        foreach (var node in nodes)
        {
            if (node == null || !IsTunnel(node) || !seen.Add(node.IndexId ?? string.Empty))
            {
                continue;
            }
            var error = await StartAsync(node);
            if (error != null)
            {
                await StopAllAsync();
                return error;
            }
        }
        return null;
    }

    public async Task StopAllAsync()
    {
        foreach (var process in _running.Values.ToList())
        {
            try
            {
                await process.StopAsync();
                process.Dispose();
            }
            catch (Exception ex)
            {
                Logging.SaveLog(_tag, ex);
            }
        }
        _running.Clear();
    }

    private async Task<string?> StartAsync(ProfileItem node)
    {
        var extra = node.GetProtocolExtra();
        var kind = extra.TunnelKind!;
        var name = NameOf(kind);
        var program = FindProgram(kind);
        if (program == null)
        {
            return $"{name}: its client program is not in {FolderOf(kind)}. Download v2pher again, or put the program there.";
        }
        if (node.Port is <= 0 or > 65535)
        {
            return $"{name}: the local port of \"{node.Remarks}\" is not a port number.";
        }

        string arguments;
        try
        {
            arguments = kind == MasterDns ? MasterDnsArguments(node, extra) : DnsttArguments(node, extra);
        }
        catch (Exception ex)
        {
            return $"{name}: {ex.Message}";
        }

        try
        {
            if (Relay != null)
            {
                await Relay(false, $"Starting the {name} client for \"{node.Remarks}\" on 127.0.0.1:{node.Port}");
            }
            if (Utils.IsNonWindows())
            {
                // A zip does not always keep the mark that lets a file run
                await Utils.SetLinuxChmod(program);
            }
            var process = new ProcessService(program, arguments, FolderOf(kind), true, false, null, Relay);
            await process.StartAsync();
            _running[node.IndexId] = process;

            // The tunnel is usable once its port answers. A DNS tunnel can take a while to find resolvers that work,
            // so the cores are not kept waiting for long: they start, and the connection comes up when the tunnel does.
            for (var i = 0; i < 48; i++)
            {
                if (process.HasExited)
                {
                    _running.Remove(node.IndexId);
                    return $"{name}: its client stopped right after starting. The Logs page has what it said; the domain, key or resolvers of \"{node.Remarks}\" are the usual cause.";
                }
                if (await IsListeningAsync(node.Port))
                {
                    return null;
                }
                await Task.Delay(250);
            }
            if (Relay != null)
            {
                await Relay(false, $"The {name} client is still looking for a working path; the connection will come up when it finds one.");
            }
            return null;
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
            return $"{name}: its client could not be started ({ex.Message}).";
        }
    }

    private static async Task<bool> IsListeningAsync(int port)
    {
        try
        {
            using var client = new TcpClient();
            using var cancel = new CancellationTokenSource(400);
            await client.ConnectAsync(Global.Loopback, port, cancel.Token);
            return true;
        }
        catch
        {
            return false;
        }
    }

    #region MasterDNS

    /// <summary>
    /// MasterDNS reads a settings file. The file its download ships is the base, so that every setting it expects is
    /// there; the lines of this profile (domain, key, where to listen) are put over it.
    /// </summary>
    private static string MasterDnsArguments(ProfileItem node, ProtocolExtraItem extra)
    {
        var domains = SplitList(extra.TunnelDomain);
        if (domains.Count == 0)
        {
            throw new InvalidOperationException("no tunnel domain is set.");
        }
        var folder = FolderOf(MasterDns);
        var baseFile = Directory.GetFiles(folder)
            .Where(f => Path.GetFileName(f).Contains(".toml", StringComparison.OrdinalIgnoreCase))
            .OrderByDescending(f => Path.GetFileName(f).Contains("client", StringComparison.OrdinalIgnoreCase))
            .FirstOrDefault();
        var text = baseFile != null ? File.ReadAllText(baseFile) : string.Empty;

        var method = int.TryParse(extra.TunnelMethod, out var parsed) ? parsed : 1;
        text = SetTomlLine(text, "DOMAINS", "[" + string.Join(", ", domains.Select(TomlString)) + "]");
        text = SetTomlLine(text, "DATA_ENCRYPTION_METHOD", method.ToString(System.Globalization.CultureInfo.InvariantCulture));
        text = SetTomlLine(text, "ENCRYPTION_KEY", TomlString(extra.TunnelKey ?? string.Empty));
        text = SetTomlLine(text, "PROTOCOL_TYPE", TomlString("SOCKS5"));
        text = SetTomlLine(text, "LISTEN_IP", TomlString(Global.Loopback));
        text = SetTomlLine(text, "LISTEN_PORT", node.Port.ToString(System.Globalization.CultureInfo.InvariantCulture));
        text = SetTomlLine(text, "SOCKS5_AUTH", "false");
        text = SetTomlLine(text, "LOCAL_DNS_ENABLED", "false");
        text = SetTomlLine(text, "INTERACTIVE_STATS_ENABLED", "false");

        var configFile = Utils.GetBinConfigPath($"masterdns_{node.IndexId}.toml");
        File.WriteAllText(configFile, text);

        // The resolvers: this profile's own, else the list the download ships
        var resolvers = SplitList(extra.TunnelResolvers);
        string? resolversFile;
        if (resolvers.Count > 0)
        {
            resolversFile = Utils.GetBinConfigPath($"masterdns_{node.IndexId}_resolvers.txt");
            File.WriteAllLines(resolversFile, resolvers);
        }
        else
        {
            resolversFile = Directory.GetFiles(folder)
                .FirstOrDefault(f => Path.GetFileName(f).Contains("resolver", StringComparison.OrdinalIgnoreCase));
        }
        return resolversFile == null
            ? $"-config \"{configFile}\""
            : $"-config \"{configFile}\" -resolvers \"{resolversFile}\"";
    }

    private static string TomlString(string value)
    {
        return "\"" + value.Replace("\\", "\\\\").Replace("\"", "\\\"") + "\"";
    }

    private static string SetTomlLine(string text, string key, string value)
    {
        var line = $"{key} = {value}";
        var pattern = new Regex($@"^[ \t]*{Regex.Escape(key)}[ \t]*=.*$", RegexOptions.Multiline);
        if (pattern.IsMatch(text))
        {
            // A function, so that a "$" in a key or domain is not read as a group of the pattern
            return pattern.Replace(text, _ => line, 1);
        }
        return text.TrimEnd() + Environment.NewLine + line + Environment.NewLine;
    }

    #endregion MasterDNS

    #region DNSTT

    /// <summary>dnstt-client [-doh URL | -dot ADDRESS | -udp ADDRESS] -pubkey KEY DOMAIN 127.0.0.1:PORT</summary>
    private static string DnsttArguments(ProfileItem node, ProtocolExtraItem extra)
    {
        var domain = (extra.TunnelDomain ?? string.Empty).Trim();
        var key = (extra.TunnelKey ?? string.Empty).Trim();
        var resolver = SplitList(extra.TunnelResolvers).FirstOrDefault() ?? string.Empty;
        if (domain.Length == 0 || key.Length == 0 || resolver.Length == 0)
        {
            throw new InvalidOperationException("the tunnel domain, the server's public key and a resolver are all needed.");
        }
        foreach (var value in new[] { domain, key, resolver })
        {
            if (value.Any(c => char.IsWhiteSpace(c) || c == '"'))
            {
                throw new InvalidOperationException("the domain, key and resolver cannot contain spaces or quotes.");
            }
        }
        var mode = (extra.TunnelResolverMode ?? string.Empty).ToLowerInvariant();
        var how = mode switch
        {
            "dot" => $"-dot {resolver}",
            "udp" => $"-udp {resolver}",
            _ => $"-doh {resolver}",
        };
        return $"{how} -pubkey {key} {domain} {Global.Loopback}:{node.Port}";
    }

    #endregion DNSTT

    /// <summary>A list typed one per line, or with commas or spaces between.</summary>
    public static List<string> SplitList(string? text)
    {
        return (text ?? string.Empty)
            .Split(['\r', '\n', ',', ';', ' ', '\t'], StringSplitOptions.RemoveEmptyEntries)
            .Select(s => s.Trim())
            .Where(s => s.Length > 0 && !s.StartsWith('#'))
            .Distinct()
            .ToList();
    }
}
