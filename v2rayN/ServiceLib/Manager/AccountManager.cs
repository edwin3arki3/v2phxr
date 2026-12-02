using System.Text.Json.Nodes;

namespace ServiceLib.Manager;

public enum EAccountState
{
    /// <summary>Not looked at yet.</summary>
    Checking,

    /// <summary>Nobody is signed in: the app shows its sign-in screen and does nothing else.</summary>
    SignedOut,

    SignedIn,

    /// <summary>This version is older than the service allows: only the update screen is shown.</summary>
    UpdateRequired,
}

/// <summary>
/// v2pher: the account this copy of the app is used with. The app is only usable signed in, with an account the
/// service's operator made or approved, and on a version the service still allows. Signed in, the app receives the
/// servers meant for that user and reports how it is used (time, traffic, which server and where it comes out).
///
/// What the service last said holds while it cannot be reached, so that a signed-in user is not locked out by a bad
/// connection; it is asked again every few minutes.
/// </summary>
public sealed class AccountManager
{
    private static readonly Lazy<AccountManager> _instance = new(() => new());
    public static AccountManager Instance => _instance.Value;
    private const string _tag = "Account";
    private const string _defaultDownload = "https://github.com/edwin3arki3/v2phxr/releases/latest";

    private Config? _config;
    private bool _started;
    private readonly Dictionary<string, string> _locations = new();
    private Dictionary<string, (long Up, long Down, long Seconds)>? _reported;
    private DateTime _lastReport = DateTime.UtcNow;

    public EAccountState State { get; private set; } = EAccountState.Checking;

    /// <summary>What to tell the user on the sign-in screen: why they are there.</summary>
    public string Message { get; private set; } = string.Empty;

    public bool SignupOpen { get; private set; } = true;
    public bool Allowed => State == EAccountState.SignedIn;
    public string Username => _config?.HomeItem.AccountUser ?? string.Empty;
    public string RequiredVersion => _config?.HomeItem.RequiredVersion ?? string.Empty;

    public string DownloadUrl
    {
        get
        {
            var url = _config?.HomeItem.DownloadUrl;
            return url.IsNullOrEmpty() || !url!.StartsWith("https://") ? _defaultDownload : url;
        }
    }

    /// <summary>The state changed; raised on whatever thread it happened on.</summary>
    public event Action? Changed;

    /// <summary>Disconnects, when the account stops being usable. Set by the window.</summary>
    public Func<Task>? StopConnection { get; set; }

    /// <summary>The user's servers changed (signed in, signed out): fetch and show them. Set by the main view model.</summary>
    public Func<Task>? FeedChanged { get; set; }

    private string Token => _config?.HomeItem.AccountToken ?? string.Empty;

    public async Task StartAsync(Config config)
    {
        _config = config;
        if (_started)
        {
            return;
        }
        _started = true;

        // What was last known holds until the service is heard from
        Set(IsTooOld(RequiredVersion) ? EAccountState.UpdateRequired
            : Token.IsNullOrEmpty() ? EAccountState.SignedOut : EAccountState.SignedIn, string.Empty);
        try
        {
            await BuiltinFeed.SyncAsync(Allowed ? Token : null);
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
        _ = Task.Run(LoopAsync);
    }

    private async Task LoopAsync()
    {
        var round = 0;
        while (true)
        {
            try
            {
                if (round % 10 == 0)
                {
                    await CheckAsync();
                }
                await ReportUsageAsync();
            }
            catch (Exception ex)
            {
                Logging.SaveLog(_tag, ex);
            }
            round++;
            await Task.Delay(TimeSpan.FromMinutes(2));
        }
    }

    /// <summary>Asks the service whether this account and this version may still be used.</summary>
    public async Task CheckAsync()
    {
        if (_config == null)
        {
            return;
        }
        var token = Token;
        var (status, json) = await SendAsync(HttpMethod.Get, token.IsNullOrEmpty() ? "version" : "me", null, token);
        if (status == 0)
        {
            return;
        }
        await ReadVersionAsync(json);
        if (IsTooOld(RequiredVersion))
        {
            Set(EAccountState.UpdateRequired, string.Empty);
            await StopAsync();
            return;
        }
        if (token.IsNullOrEmpty())
        {
            Set(EAccountState.SignedOut, State == EAccountState.SignedOut ? Message : string.Empty);
            return;
        }
        if (status == 200)
        {
            var wasAllowed = Allowed;
            Set(EAccountState.SignedIn, string.Empty);
            if (!wasAllowed && await BuiltinFeed.SyncAsync(token))
            {
                await NotifyFeedAsync();
            }
            return;
        }
        if (status is 401 or 403)
        {
            await DropAsync(status == 403 ? "This account has been blocked." : "You have been signed out. Sign in again.");
            // Whether this version is still allowed is asked without the account now
            var (versionStatus, versionJson) = await SendAsync(HttpMethod.Get, "version", null, string.Empty);
            if (versionStatus == 200)
            {
                await ReadVersionAsync(versionJson);
                if (IsTooOld(RequiredVersion))
                {
                    Set(EAccountState.UpdateRequired, string.Empty);
                }
            }
        }
    }

    /// <summary>Signs in. Null when it worked, otherwise what to tell the user.</summary>
    public async Task<string?> SignInAsync(string username, string password)
    {
        if (_config == null)
        {
            return "The app is still starting. Try again in a moment.";
        }
        var body = new JsonObject { ["username"] = username.Trim(), ["password"] = password };
        var (status, json) = await SendAsync(HttpMethod.Post, "login", body, string.Empty);
        if (status == 0)
        {
            return "The service cannot be reached. Check your connection and try again.";
        }
        var token = json?["token"]?.GetValue<string>();
        if (status != 200 || token.IsNullOrEmpty())
        {
            return TextOf(json) ?? "Signing in did not work. Try again.";
        }
        _config.HomeItem.AccountToken = token;
        _config.HomeItem.AccountUser = json?["username"]?.GetValue<string>() ?? username.Trim();
        await ReadVersionAsync(json);
        await ConfigTextHandler.SaveConfig();
        if (IsTooOld(RequiredVersion))
        {
            Set(EAccountState.UpdateRequired, string.Empty);
            return null;
        }
        _reported = null;
        Set(EAccountState.SignedIn, string.Empty);
        try
        {
            await BuiltinFeed.SyncAsync(token);
            await NotifyFeedAsync();
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
        return null;
    }

    /// <summary>Asks the operator for an account. Whether it worked, and what to tell the user.</summary>
    public async Task<(bool Ok, string Message)> RequestAccessAsync(string username, string password)
    {
        var body = new JsonObject { ["username"] = username.Trim(), ["password"] = password };
        var (status, json) = await SendAsync(HttpMethod.Post, "signup", body, string.Empty);
        if (status == 0)
        {
            return (false, "The service cannot be reached. Check your connection and try again.");
        }
        return status == 200
            ? (true, "Your request was sent. You can sign in with this username and password once it is approved.")
            : (false, TextOf(json) ?? "The request could not be sent. Try again.");
    }

    public async Task SignOutAsync()
    {
        var token = Token;
        if (!token.IsNullOrEmpty())
        {
            await SendAsync(HttpMethod.Post, "logout", new JsonObject(), token);
        }
        await DropAsync(string.Empty);
    }

    /// <summary>The country the given server comes out in, as Home found it; goes into the usage report.</summary>
    public void NoteLocation(string? indexId, string? country)
    {
        if (indexId.IsNullOrEmpty() || country.IsNullOrEmpty())
        {
            return;
        }
        lock (_locations)
        {
            _locations[indexId!] = country!;
        }
    }

    // ------------------------------------------------------------------ inside

    private void Set(EAccountState state, string message)
    {
        if (State == state && Message == message)
        {
            return;
        }
        State = state;
        Message = message;
        try
        {
            Changed?.Invoke();
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    /// <summary>The account is gone from this copy: its key, its servers, and the connection.</summary>
    private async Task DropAsync(string message)
    {
        if (_config == null)
        {
            return;
        }
        _config.HomeItem.AccountToken = null;
        await ConfigTextHandler.SaveConfig();
        Set(EAccountState.SignedOut, message);
        await StopAsync();
        try
        {
            if (await BuiltinFeed.SyncAsync(null))
            {
                await NotifyFeedAsync();
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private async Task StopAsync()
    {
        try
        {
            if (StopConnection != null)
            {
                await StopConnection();
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private async Task NotifyFeedAsync()
    {
        try
        {
            if (FeedChanged != null)
            {
                await FeedChanged();
            }
        }
        catch (Exception ex)
        {
            Logging.SaveLog(_tag, ex);
        }
    }

    private async Task ReadVersionAsync(JsonNode? json)
    {
        if (_config == null || json is not JsonObject found || !found.ContainsKey("required_version"))
        {
            return;
        }
        var required = found["required_version"]?.GetValue<string>() ?? string.Empty;
        var url = found["download_url"]?.GetValue<string>() ?? string.Empty;
        SignupOpen = found["signup_open"]?.GetValue<bool>() ?? true;
        if (_config.HomeItem.RequiredVersion != required || _config.HomeItem.DownloadUrl != url)
        {
            _config.HomeItem.RequiredVersion = required;
            _config.HomeItem.DownloadUrl = url;
            await ConfigTextHandler.SaveConfig();
        }
    }

    private static bool IsTooOld(string? required)
    {
        return Version.TryParse(required, out var needed)
            && Version.TryParse(BuiltinFeed.AppVersion, out var mine)
            && mine < needed;
    }

    private static string? TextOf(JsonNode? json)
    {
        try
        {
            var text = json?["message"]?.GetValue<string>();
            return text.IsNullOrEmpty() ? null : text;
        }
        catch
        {
            return null;
        }
    }

    /// <summary>
    /// Asks the service, at each of its addresses in turn, through the VPN and directly. Status 0 when none of them
    /// answered as the service does; an error page of something in between is not an answer.
    /// </summary>
    private static async Task<(int Status, JsonNode? Json)> SendAsync(HttpMethod method, string route, JsonObject? body, string token)
    {
        foreach (var address in BuiltinFeed.Bases)
        {
            try
            {
                using var client = new HttpClient(HttpClientHelper.Instance.CreateFallbackHandler(true, new System.Net.CookieContainer()))
                {
                    Timeout = TimeSpan.FromSeconds(20),
                };
                using var request = new HttpRequestMessage(method, $"{address}/api/{route}");
                request.Headers.TryAddWithoutValidation("X-V2pher-Version", BuiltinFeed.AppVersion);
                request.Headers.TryAddWithoutValidation("X-V2pher-Platform", BuiltinFeed.Platform);
                if (!token.IsNullOrEmpty())
                {
                    request.Headers.TryAddWithoutValidation("Authorization", $"Bearer {token}");
                }
                if (body != null)
                {
                    request.Content = new StringContent(body.ToJsonString(), Encoding.UTF8, "application/json");
                }
                using var response = await client.SendAsync(request);
                var status = (int)response.StatusCode;
                if (status >= 500)
                {
                    continue;
                }
                var text = await response.Content.ReadAsStringAsync();
                JsonNode? json = null;
                try
                {
                    json = JsonNode.Parse(text);
                }
                catch
                {
                    // Not the service's answer
                }
                if (json is JsonObject)
                {
                    return (status, json);
                }
            }
            catch (Exception ex)
            {
                Logging.SaveLog($"{_tag} {route}: {ex.Message}");
            }
        }
        return (0, null);
    }

    /// <summary>
    /// Reports what was used since the last report: per server, the time connected and the traffic. Servers of the
    /// service go by their names; the user's own servers are counted together, unnamed.
    /// </summary>
    private async Task ReportUsageAsync()
    {
        if (!Allowed || _config == null)
        {
            return;
        }
        List<ServerStatItem> stats;
        try
        {
            stats = StatisticsManager.Instance.ServerStat?.ToList() ?? [];
        }
        catch
        {
            return;
        }
        var now = stats.Where(s => !s.IndexId.IsNullOrEmpty())
            .GroupBy(s => s.IndexId)
            .ToDictionary(g => g.Key, g => (Up: g.First().TotalUp, Down: g.First().TotalDown, Seconds: g.First().ConnectedSeconds));
        if (_reported == null)
        {
            // The first look only notes where the counters stand
            _reported = now;
            _lastReport = DateTime.UtcNow;
            return;
        }

        var elapsed = (long)(DateTime.UtcNow - _lastReport).TotalSeconds + 120;
        var entries = new JsonArray();
        foreach (var (id, current) in now)
        {
            _reported.TryGetValue(id, out var before);
            var up = current.Up - before.Up;
            var down = current.Down - before.Down;
            var seconds = current.Seconds - before.Seconds;
            // Counters that went back (statistics cleared) or jumped (totals of earlier days seen for the first
            // time) say nothing about now
            if (up < 0 || down < 0 || seconds < 0 || seconds > elapsed || (up == 0 && down == 0 && seconds == 0))
            {
                continue;
            }
            var profile = await ConfigDbQuery.GetProfileItem(id);
            var ours = profile?.Subid == BuiltinFeed.SubId;
            string place;
            lock (_locations)
            {
                place = _locations.GetValueOrDefault(id, string.Empty);
            }
            entries.Add(new JsonObject
            {
                ["name"] = ours ? (profile!.Remarks.IsNullOrEmpty() ? profile.Address : profile.Remarks) : "Own servers",
                ["location"] = place,
                ["seconds"] = seconds,
                ["up"] = up,
                ["down"] = down,
            });
        }
        if (entries.Count == 0)
        {
            _reported = now;
            _lastReport = DateTime.UtcNow;
            return;
        }
        var (status, _) = await SendAsync(HttpMethod.Post, "stats", new JsonObject { ["servers"] = entries }, Token);
        if (status == 200)
        {
            _reported = now;
            _lastReport = DateTime.UtcNow;
        }
        else if (status is 401 or 403)
        {
            await CheckAsync();
        }
    }
}
