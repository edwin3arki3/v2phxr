namespace ServiceLib;

/// <summary>
/// v2pher: the app's own source of servers, from the service this app belongs to. Each signed-in user gets the
/// servers the service gives that user (see AccountManager); what is taken away disappears at the next update.
///
/// The feed answers like any subscription: server links one per line, as text or base64. Lines that start with
/// '#' are instructions to the app rather than servers:
///   #profile-update-interval: 2          how often the app asks again, in hours (0.5 is half an hour)
///   #profile-title: My servers           the name the group has in the app
///   #v2pher-fragment: tlshello,100-200,10-20      TLS fragmenting for every server: packets, length, delay
///   #v2pher-fragment: off                no fragmenting
/// One server gets its own fragment from its link: ...&fragment=tlshello,100-200,10-20#name
/// </summary>
public static class BuiltinFeed
{
    /// <summary>The fixed id of the feed among the subscriptions.</summary>
    public const string SubId = "v2pher-feed";

    public const string Name = "v2pher";

    /// <summary>
    /// The addresses of the service, the same service behind each. The first is asked first; the others are asked
    /// when it does not answer.
    /// </summary>
    public static readonly string[] Bases =
    [
        "https://v2phxr.chaparaty.ir",
        "https://v2phxr.cairnai.de",
    ];

    /// <summary>Minutes between updates until the feed itself says otherwise.</summary>
    public const int DefaultIntervalMinutes = 60;

    public static bool IsFeed(SubItem? sub)
    {
        return sub?.Id == SubId;
    }

    // Only the numbers: "1.7.0" of "1.7.0-suffix"
    public static string AppVersion => System.Text.RegularExpressions.Regex.Match(Utils.GetVersionInfo(), "^[0-9]+([.][0-9]+){1,3}").Value;

    public static string Platform => Utils.IsWindows() ? "Windows"
        : System.Runtime.InteropServices.RuntimeInformation.IsOSPlatform(System.Runtime.InteropServices.OSPlatform.OSX) ? "macOS" : "Linux";

    /// <summary>
    /// Makes the feed among the subscriptions what the account says: with a key, the feed of that user; with none,
    /// no feed and none of its servers. True when something was added, changed or removed.
    /// </summary>
    public static async Task<bool> SyncAsync(string? token)
    {
        var sub = await ConfigDbQuery.GetSubItem(SubId);
        if (token.IsNullOrEmpty())
        {
            if (sub == null)
            {
                return false;
            }
            await ConfigDbHandler.DeleteSubItem(SubId);
            return true;
        }

        var url = $"{Bases[0]}/api/feed";
        var mirrors = string.Join(",", Bases.Skip(1).Select(b => $"{b}/api/feed"));
        var headers = new System.Text.Json.Nodes.JsonObject
        {
            ["Authorization"] = $"Bearer {token}",
            ["X-V2pher-Version"] = AppVersion,
            ["X-V2pher-Platform"] = Platform,
        }.ToJsonString();

        if (sub == null)
        {
            await ConfigDbHandler.AddSubItem(new SubItem
            {
                Id = SubId,
                Remarks = Name,
                Url = url,
                MirrorUrl = mirrors,
                MoreUrl = string.Empty,
                RequestHeaders = headers,
                Enabled = true,
                AutoUpdateInterval = DefaultIntervalMinutes,
            });
            return true;
        }
        if (sub.Url != url || (sub.MirrorUrl ?? string.Empty) != mirrors || sub.RequestHeaders != headers || !sub.Enabled || sub.AutoUpdateInterval <= 0)
        {
            sub.Url = url;
            sub.MirrorUrl = mirrors;
            sub.RequestHeaders = headers;
            sub.Enabled = true;
            // Fetched again at the scheduler's next round
            sub.UpdateTime = 0;
            if (sub.AutoUpdateInterval <= 0)
            {
                sub.AutoUpdateInterval = DefaultIntervalMinutes;
            }
            await ConfigDbHandler.AddSubItem(sub);
            return true;
        }
        return false;
    }

    /// <summary>True for an answer that is the feed and has no server in it: the user's servers were all taken away.</summary>
    public static bool IsEmptyFeed(string? body)
    {
        if (body.IsNullOrEmpty())
        {
            return false;
        }
        var text = body!;
        try
        {
            if (Utils.IsBase64String(text))
            {
                text = Utils.Base64Decode(text);
            }
        }
        catch
        {
            // Not base64: read as it is
        }
        return text.TrimStart().StartsWith("#v2pher-feed:") && !text.Contains("://");
    }

    /// <summary>The instructions in what a subscription answered: the '#' lines, by name.</summary>
    public static Dictionary<string, string> ReadDirectives(string? body)
    {
        var found = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        if (body.IsNullOrEmpty())
        {
            return found;
        }
        var text = body!;
        try
        {
            if (Utils.IsBase64String(text))
            {
                text = Utils.Base64Decode(text);
            }
        }
        catch
        {
            // Not base64 after all: read as it is
        }
        foreach (var raw in text.Split('\n'))
        {
            var line = raw.Trim();
            if (!line.StartsWith('#'))
            {
                continue;
            }
            line = line.TrimStart('#').Trim();
            var colon = line.IndexOf(':');
            if (colon <= 0)
            {
                continue;
            }
            found[line[..colon].Trim()] = line[(colon + 1)..].Trim();
        }
        return found;
    }

    /// <summary>
    /// Follows the instructions a subscription sent along with its servers. How often to update is taken from any
    /// subscription; the name and the fragment settings only from the app's own feed, which is the only one trusted
    /// to change how the app behaves.
    /// </summary>
    public static async Task ApplyDirectivesAsync(Config config, SubItem sub, string? body)
    {
        var found = ReadDirectives(body);
        if (found.Count == 0)
        {
            return;
        }

        var changed = false;
        if (found.TryGetValue("profile-update-interval", out var hoursText)
            && double.TryParse(hoursText, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var hours)
            && hours > 0)
        {
            var minutes = (int)Math.Clamp(Math.Round(hours * 60), 5, 60 * 24 * 30);
            if (sub.AutoUpdateInterval != minutes)
            {
                sub.AutoUpdateInterval = minutes;
                changed = true;
            }
        }

        if (IsFeed(sub))
        {
            if (found.TryGetValue("profile-title", out var title) && !title.IsNullOrEmpty() && title.Length <= 60 && sub.Remarks != title)
            {
                sub.Remarks = title;
                changed = true;
            }
            if (found.TryGetValue("v2pher-fragment", out var fragment))
            {
                await ApplyFragmentAsync(config, fragment);
            }
        }

        if (changed)
        {
            await ConfigDbHandler.AddSubItem(sub);
        }
    }

    private static async Task ApplyFragmentAsync(Config config, string value)
    {
        value = value.Trim();
        var before = $"{config.CoreBasicItem.EnableFragment}|{config.Fragment4RayItem?.Packets}|{Utils.List2String(config.Fragment4RayItem?.Lengths)}|{Utils.List2String(config.Fragment4RayItem?.Delays)}";

        if (value.Equals("off", StringComparison.OrdinalIgnoreCase))
        {
            config.CoreBasicItem.EnableFragment = false;
        }
        else
        {
            // packets,length,delay: tlshello,100-200,10-20. Several lengths or delays are separated by '|'.
            var parts = value.Split(',').Select(part => part.Trim()).ToArray();
            if (parts.Length < 3 || parts.Any(part => part.Length == 0 || part.Length > 40))
            {
                return;
            }
            config.Fragment4RayItem ??= new();
            config.Fragment4RayItem.Packets = parts[0];
            config.Fragment4RayItem.Lengths = parts[1].Split('|').Select(part => part.Trim()).Where(part => part.Length > 0).ToList();
            config.Fragment4RayItem.Delays = parts[2].Split('|').Select(part => part.Trim()).Where(part => part.Length > 0).ToList();
            config.CoreBasicItem.EnableFragment = true;
        }

        var after = $"{config.CoreBasicItem.EnableFragment}|{config.Fragment4RayItem?.Packets}|{Utils.List2String(config.Fragment4RayItem?.Lengths)}|{Utils.List2String(config.Fragment4RayItem?.Delays)}";
        if (before != after)
        {
            await ConfigTextHandler.SaveConfig();
            Logging.SaveLog($"The feed set fragmenting to: {value}. It applies from the next connection.");
        }
    }
}
