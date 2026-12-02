using System.Text.RegularExpressions;

namespace v2rayN.Desktop.Views;

/// <summary>v2pher: a subscription as the Servers page shows it: where it comes from, how many servers, how fresh.</summary>
public sealed class SubCard
{
    public SubItem Sub { get; init; }
    public string Name { get; init; } = string.Empty;
    public string Host { get; init; } = string.Empty;
    public string Facts { get; init; } = string.Empty;

    /// <summary>False for the app's own feed, which is not the user's to edit or remove.</summary>
    public bool CanEdit { get; init; } = true;
}

/// <summary>v2pher: one hop of a saved chain, as its card on the Servers page shows it.</summary>
public sealed class ChainHopChip
{
    public string Name { get; init; } = string.Empty;
    public Bitmap? Flag { get; init; }
    public bool HasFlag => Flag != null;

    /// <summary>Every hop but the first has the arrow of the link before it.</summary>
    public bool ShowArrow { get; init; }
}

/// <summary>v2pher: a saved chain as the Servers page shows it: its name and state, and its hops linked in order.</summary>
public sealed class ChainCard
{
    public ServerCard Card { get; init; }
    public List<ChainHopChip> Hops { get; init; } = [];
    public string CountText => Hops.Count == 1 ? "CHAIN OF 1" : $"CHAIN OF {Hops.Count}";
}

/// <summary>How the cards of the Servers page are ordered.</summary>
public enum EServerSort
{
    MostUsed,
    Fastest,
    Name,
    Location,
}

/// <summary>
/// v2pher: one server as the Servers page shows it: where it is, whether it is fit to connect through, how much
/// went through it and for how long. A picture of a <see cref="ProfileItemModel" /> at one moment; the page makes the
/// cards again when the servers change.
/// </summary>
public sealed class ServerCard
{
    private static readonly IBrush Green = new SolidColorBrush(Color.Parse("#35E07A"));
    private static readonly IBrush Yellow = new SolidColorBrush(Color.Parse("#FFD21F"));
    private static readonly IBrush Red = new SolidColorBrush(Color.Parse("#FF5A36"));
    private static readonly IBrush Dim = new SolidColorBrush(Color.Parse("#6F6C66"));
    private static readonly IBrush Edge = new SolidColorBrush(Color.Parse("#2E2E31"));
    private static readonly Regex _ipInfo = new(@"\(([A-Za-z]{2})\)", RegexOptions.Compiled);
    private static readonly Dictionary<string, Bitmap?> _flags = new(StringComparer.OrdinalIgnoreCase);

    /// <summary>
    /// The site being checked across the servers, by its host; null when the ordinary test is in use. While it is
    /// set, a card says whether its server opens that site, and how fast.
    /// </summary>
    public static string? SiteName { get; set; }

    public ProfileItemModel Item { get; }
    public string Name { get; private set; }
    public string Meta { get; }
    public string Country { get; }
    public string CountryCode { get; }
    public Bitmap? Flag { get; }
    public bool HasFlag => Flag != null;
    public bool NoFlag => Flag == null;
    public bool IsActive { get; }
    public bool NotActive => !IsActive;
    public IBrush Outline { get; }
    public string StatusText { get; }
    public IBrush StatusBrush { get; }
    public string Used { get; }
    public string Time { get; }
    public long Bytes { get; }
    public long Seconds { get; }
    public int Delay { get; }

    public ServerCard(ProfileItemModel item, ServerStatItem? stat)
    {
        Item = item;
        Name = string.IsNullOrWhiteSpace(item.Remarks) ? (item.Address ?? "Server") : item.Remarks;
        IsActive = item.IsActive;
        Outline = IsActive ? Green : Edge;
        Delay = item.Delay;

        // What it is: the protocol, how it travels, and where to
        var parts = new List<string> { item.ConfigType.ToString() };

        if (!string.IsNullOrEmpty(item.Network))
        {
            parts.Add(item.Network);
        }
        if (!string.IsNullOrEmpty(item.StreamSecurity))
        {
            parts.Add(item.StreamSecurity);
        }
        if (!string.IsNullOrEmpty(item.Address) && item.Port > 0)
        {
            parts.Add($"{item.Address}:{item.Port}");
        }
        Meta = string.Join("  ·  ", parts);

        // Where it is: what the last test found, else a flag in the name
        CountryCode = FindCountry(item);
        var country = CountryCatalog.Find(CountryCode);
        if (country != null)
        {
            // The card draws the flag itself; a flag emoji at the start of the name would say it twice.
            Name = StripLeadingFlag(Name);
        }
        Country = country?.Name.ToUpperInvariant() ?? "LOCATION NOT KNOWN YET";
        Flag = LoadFlag(country?.Code);

        // Whether it is fit to connect through: what the last test said
        if (SiteName is { } site)
        {
            // A site is being checked: the delay is the time that site took to answer through this server
            if (item.Delay > 0)
            {
                StatusText = $"Opens {site}: answered in {item.Delay} ms";
                StatusBrush = item.Delay > 1500 ? Yellow : Green;
            }
            else if (item.Delay < 0)
            {
                StatusText = $"Does not open {site}";
                StatusBrush = Red;
            }
            else
            {
                StatusText = $"Checking {site}";
                StatusBrush = Dim;
            }
        }
        else if (item.Delay > 0)
        {
            var slow = item.Delay > 800;
            StatusText = slow ? $"Slow: answered in {item.Delay} ms" : $"Ready: answered in {item.Delay} ms";
            StatusBrush = slow ? Yellow : Green;
        }
        else if (item.Delay < 0)
        {
            StatusText = "Not reachable in the last test";
            StatusBrush = Red;
        }
        else
        {
            StatusText = "Not tested yet";
            StatusBrush = Dim;
        }

        Bytes = stat == null ? 0 : stat.TotalUp + stat.TotalDown;
        Seconds = stat?.ConnectedSeconds ?? 0;
        Used = Bytes > 0 ? Utils.HumanFy(Bytes) : "Nothing yet";
        Time = Duration(Seconds);
    }

    /// <summary>Everything the card shows, in one string: two cards with the same string look the same.</summary>
    public static string Signature(ProfileItemModel item, ServerStatItem? stat)
    {
        var megabytes = stat == null ? 0 : (stat.TotalUp + stat.TotalDown) / 1048576;
        var minutes = (stat?.ConnectedSeconds ?? 0) / 60;
        return $"{item.IndexId}|{item.Remarks}|{item.IsActive}|{item.Delay}|{item.IpInfo}|{item.Address}|{item.Port}|{megabytes}|{minutes}|{SiteName}";
    }

    private static string Duration(long seconds)
    {
        if (seconds < 60)
        {
            return "Not used yet";
        }
        var hours = seconds / 3600;
        var minutes = seconds % 3600 / 60;
        return hours > 0 ? $"{hours} h {minutes} min" : $"{minutes} min";
    }

    public static string FindCountry(ProfileItemModel item)
    {
        var match = _ipInfo.Match(item.IpInfo ?? string.Empty);
        if (match.Success)
        {
            return match.Groups[1].Value.ToUpperInvariant();
        }

        // A flag emoji in the name is two regional indicator letters; subscriptions often name servers that way.
        var name = item.Remarks ?? string.Empty;
        for (var i = 0; i + 3 < name.Length; i++)
        {
            if (!char.IsHighSurrogate(name[i]) || !char.IsHighSurrogate(name[i + 2]))
            {
                continue;
            }
            var first = char.ConvertToUtf32(name[i], name[i + 1]) - 0x1F1E6;
            var second = char.ConvertToUtf32(name[i + 2], name[i + 3]) - 0x1F1E6;
            if (first is >= 0 and < 26 && second is >= 0 and < 26)
            {
                return $"{(char)('A' + first)}{(char)('A' + second)}";
            }
        }
        return string.Empty;
    }

    private static string StripLeadingFlag(string name)
    {
        var text = name.TrimStart();
        if (text.Length >= 4 && char.IsHighSurrogate(text[0]) && char.IsHighSurrogate(text[2]))
        {
            var first = char.ConvertToUtf32(text[0], text[1]) - 0x1F1E6;
            var second = char.ConvertToUtf32(text[2], text[3]) - 0x1F1E6;
            if (first is >= 0 and < 26 && second is >= 0 and < 26)
            {
                var rest = text[4..].Trim();
                return rest.Length > 0 ? rest : name;
            }
        }
        return name;
    }

    /// <summary>The flag of a country, by its two letters; null when there is none.</summary>
    public static Bitmap? FlagOf(string? code)
    {
        return LoadFlag(code);
    }

    private static Bitmap? LoadFlag(string? code)
    {
        if (string.IsNullOrEmpty(code))
        {
            return null;
        }
        if (_flags.TryGetValue(code, out var cached))
        {
            return cached;
        }
        Bitmap? bitmap = null;
        try
        {
            bitmap = new Bitmap(AssetLoader.Open(new Uri($"avares://v2pher/Assets/Flags/{code.ToLowerInvariant()}.png")));
        }
        catch
        {
        }
        _flags[code] = bitmap;
        return bitmap;
    }
}
