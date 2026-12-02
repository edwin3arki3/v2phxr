namespace ServiceLib.ViewModels;

/// <summary>
/// v2pher: the editor of the three kinds of server v2pher adds to the base: SSH, MasterDNS and DNSTT.
/// An SSH server is a protocol the sing-box core speaks. A DNS tunnel is a program that opens a local port
/// (<see cref="TunnelHelperManager" />); its profile is a SOCKS or SSH server at that port, with the tunnel's settings
/// kept beside it.
/// </summary>
public partial class QuickServerViewModel : MyReactiveObject, ICloseable
{
    public const string KindSsh = "ssh";

    public event EventHandler? RequestClose;

    /// <summary>"ssh", "masterdns" or "dnstt".</summary>
    [Reactive] public partial string Kind { get; set; }

    [Reactive] public partial string Remarks { get; set; }

    // SSH, and what a DNSTT tunnel leads to when that is an SSH server
    [Reactive] public partial string Address { get; set; }
    [Reactive] public partial string Port { get; set; }
    [Reactive] public partial string Username { get; set; }
    [Reactive] public partial string Password { get; set; }
    [Reactive] public partial string PrivateKey { get; set; }
    [Reactive] public partial string HostKey { get; set; }

    // The tunnel
    [Reactive] public partial string Domain { get; set; }
    [Reactive] public partial string Key { get; set; }
    [Reactive] public partial string Method { get; set; }
    [Reactive] public partial string Resolvers { get; set; }
    [Reactive] public partial string ResolverMode { get; set; }
    [Reactive] public partial string Inner { get; set; }
    [Reactive] public partial string LocalPort { get; set; }

    [Reactive] public partial string Error { get; set; }

    public ReactiveCommand<RxVoid, RxVoid> SaveCmd { get; }

    public bool IsNew { get; }

    private readonly ProfileItem _item;

    /// <param name="item">A new profile, or the one to edit.</param>
    /// <param name="kind">The kind to add; null to take it from the profile being edited.</param>
    public QuickServerViewModel(ProfileItem item, string? kind)
    {
        _config = ConfigTextHandler.Config;
        _item = item;
        IsNew = item.IndexId.IsNullOrEmpty();
        var extra = item.GetProtocolExtra();

        Kind = kind ?? (extra.TunnelKind.IsNullOrEmpty() ? KindSsh : extra.TunnelKind!);
        Remarks = item.Remarks ?? string.Empty;
        Username = item.Username ?? string.Empty;
        Password = item.Password ?? string.Empty;
        PrivateKey = extra.SshPrivateKey ?? string.Empty;
        HostKey = extra.SshHostKey ?? string.Empty;
        Domain = extra.TunnelDomain ?? string.Empty;
        Key = extra.TunnelKey ?? string.Empty;
        Method = extra.TunnelMethod ?? "1";
        Resolvers = extra.TunnelResolvers ?? string.Empty;
        ResolverMode = extra.TunnelResolverMode.IsNullOrEmpty() ? "doh" : extra.TunnelResolverMode!;
        Inner = item.ConfigType == EConfigType.SSH && Kind != KindSsh ? "ssh" : "socks";
        Error = string.Empty;

        if (Kind == KindSsh)
        {
            Address = item.Address ?? string.Empty;
            Port = item.Port > 0 ? item.Port.ToString() : "22";
            LocalPort = string.Empty;
        }
        else
        {
            Address = string.Empty;
            Port = string.Empty;
            LocalPort = item.Port > 0 ? item.Port.ToString() : FreePort().ToString();
        }

        SaveCmd = ReactiveCommand.CreateFromTask(SaveAsync);
    }

    private static int FreePort()
    {
        try
        {
            return Utils.GetFreePort(18000);
        }
        catch
        {
            return 18000;
        }
    }

    private async Task SaveAsync()
    {
        Error = Check();
        if (Error.Length > 0)
        {
            return;
        }

        var tunnel = Kind != KindSsh;
        var ssh = !tunnel || Inner == "ssh";
        _item.Remarks = Remarks.Trim();
        _item.Username = Username.Trim();
        _item.Password = Password;
        if (tunnel)
        {
            _item.Address = Global.Loopback;
            _item.Port = int.Parse(LocalPort.Trim());
        }
        else
        {
            _item.Address = Address.Trim();
            _item.Port = int.Parse(Port.Trim());
        }

        _item.SetProtocolExtra(_item.GetProtocolExtra() with
        {
            SshPrivateKey = ssh ? PrivateKey.Trim().NullIfEmpty() : null,
            SshHostKey = ssh ? HostKey.Trim().NullIfEmpty() : null,
            TunnelKind = tunnel ? Kind : null,
            TunnelDomain = tunnel ? Domain.Trim().NullIfEmpty() : null,
            TunnelKey = tunnel ? Key.Trim().NullIfEmpty() : null,
            TunnelMethod = Kind == TunnelHelperManager.MasterDns ? Method.Trim().NullIfEmpty() : null,
            TunnelResolvers = tunnel ? Resolvers.Trim().NullIfEmpty() : null,
            TunnelResolverMode = Kind == TunnelHelperManager.Dnstt ? ResolverMode : null,
        });

        // An SSH profile runs on sing-box; a tunnel that leads to a SOCKS server runs on either core.
        int result;
        if (ssh)
        {
            result = await ConfigDbHandler.AddSshServer(_item);
        }
        else
        {
            if (_item.CoreType == ECoreType.sing_box && _item.ConfigType == EConfigType.SSH)
            {
                _item.CoreType = null;
            }
            result = await ConfigDbHandler.AddSocksServer(_item);
        }

        if (result == 0)
        {
            NoticeManager.Instance.Enqueue(ResUI.OperationSuccess);
            RequestClose?.Invoke(this, EventArgs.Empty);
        }
        else
        {
            Error = "The server could not be saved. Check the fields and try again.";
        }
    }

    /// <summary>What is wrong with the fields, in words; empty when nothing is.</summary>
    private string Check()
    {
        if (Remarks.Trim().Length == 0)
        {
            return "Give the server a name.";
        }
        static bool IsPort(string text) => int.TryParse(text.Trim(), out var port) && port is > 0 and <= 65535;

        var tunnel = Kind != KindSsh;
        if (!tunnel)
        {
            if (Address.Trim().Length == 0)
            {
                return "Enter the server's address.";
            }
            if (!IsPort(Port))
            {
                return "The port must be a number from 1 to 65535. SSH usually listens on 22.";
            }
        }
        else
        {
            if (Domain.Trim().Length == 0)
            {
                return "Enter the tunnel domain: the domain the server answers DNS queries for.";
            }
            if (!IsPort(LocalPort))
            {
                return "The local port must be a number from 1 to 65535.";
            }
            if (Kind == TunnelHelperManager.Dnstt)
            {
                if (Key.Trim().Length == 0)
                {
                    return "Enter the server's public key (the text in its server.pub file).";
                }
                if (TunnelHelperManager.SplitList(Resolvers).Count == 0)
                {
                    return ResolverMode == "doh"
                        ? "Enter a DNS-over-HTTPS resolver, for example https://dns.google/dns-query."
                        : "Enter a resolver, for example 8.8.8.8:53 for UDP or dns.google:853 for DNS over TLS.";
                }
            }
            else if (Key.Trim().Length == 0)
            {
                return "Enter the encryption key the MasterDNS server was set up with.";
            }
        }

        if ((!tunnel || Inner == "ssh") && Username.Trim().Length == 0)
        {
            return "Enter the SSH user name.";
        }
        if ((!tunnel || Inner == "ssh") && Password.Length == 0 && PrivateKey.Trim().Length == 0)
        {
            return "Enter the SSH password, or paste a private key.";
        }
        return string.Empty;
    }
}
