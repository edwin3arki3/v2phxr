namespace ServiceLib.ViewModels;

/// <summary>
/// v2pher: one row of the excluded-apps list as the window edits it.
/// </summary>
public class ExcludedAppRow
{
    public string Name { get; set; }
    public string Process { get; set; }
    public string? Path { get; set; }
    public bool Enabled { get; set; } = true;
    public bool InProxyMode { get; set; } = true;
    public bool InTunMode { get; set; } = true;

    public string Initial => Name.IsNullOrEmpty() ? "?" : Name.Trim()[..1].ToUpperInvariant();
    public bool IsBoth => InProxyMode && InTunMode;
    public bool IsProxyOnly => InProxyMode && !InTunMode;
    public bool IsTunOnly => !InProxyMode && InTunMode;
}

/// <summary>
/// v2pher: a program that is running now and can be excluded with one click.
/// </summary>
public class RunningAppItem
{
    public string Name { get; set; }
    public string Process { get; set; }
    public string? Path { get; set; }
    public bool HasWindow { get; set; }

    public string Initial => Name.IsNullOrEmpty() ? "?" : Name.Trim()[..1].ToUpperInvariant();
}

/// <summary>
/// v2pher: the Excluded apps window. Apps on the list connect directly, in system proxy mode, in TUN mode, or in both.
/// Saving writes <see cref="Config.ExcludedAppsItem" />; the main window then reloads the core.
/// </summary>
public partial class ExcludedAppsViewModel : MyReactiveObject, ICloseable
{
    public event EventHandler? RequestClose;

    public ObservableCollection<ExcludedAppRow> Apps { get; } = [];
    public ObservableCollection<RunningAppItem> RunningApps { get; } = [];

    [Reactive] public partial bool Enabled { get; set; }

    public ReactiveCommand<RxVoid, RxVoid> SaveCmd { get; }

    private List<RunningAppItem> _allRunning = [];
    private string _filter = string.Empty;
    private readonly bool _demo;

    /// <summary>A model with sample apps, for previews and screenshots. Reads and writes nothing outside itself.</summary>
    public static ExcludedAppsViewModel CreateDemo()
    {
        var vm = new ExcludedAppsViewModel(true) { Enabled = true };
        vm.Apps.Add(new ExcludedAppRow { Name = "Bank app", Process = "bank.exe" });
        vm.Apps.Add(new ExcludedAppRow { Name = "Game launcher", Process = "launcher.exe", InTunMode = false });
        vm.Apps.Add(new ExcludedAppRow { Name = "Video player", Process = "player.exe", InProxyMode = false });
        vm.RunningApps.Add(new RunningAppItem { Name = "Browser", Process = "browser.exe" });
        vm.RunningApps.Add(new RunningAppItem { Name = "Code editor", Process = "editor.exe" });
        vm.RunningApps.Add(new RunningAppItem { Name = "Music", Process = "music.exe" });
        vm.RunningApps.Add(new RunningAppItem { Name = "Chat", Process = "chat.exe" });
        return vm;
    }

    private ExcludedAppsViewModel(bool demo)
    {
        _demo = demo;
        SaveCmd = ReactiveCommand.CreateFromTask(async () => await Task.CompletedTask);
    }

    public ExcludedAppsViewModel()
    {
        _config = ConfigTextHandler.Config;

        var item = _config.ExcludedAppsItem ?? new ExcludedAppsItem();
        Enabled = item.Enabled;
        foreach (var app in item.Apps ?? [])
        {
            if (app.Process.IsNullOrEmpty())
            {
                continue;
            }
            Apps.Add(new ExcludedAppRow
            {
                Name = app.Name.IsNullOrEmpty() ? app.Process : app.Name,
                Process = app.Process,
                Path = app.Path,
                Enabled = app.Enabled,
                InProxyMode = app.InProxyMode,
                InTunMode = app.InTunMode,
            });
        }

        SaveCmd = ReactiveCommand.CreateFromTask(async () =>
        {
            await SaveSettingAsync();
        });
    }

    /// <summary>Reads the programs running now, off the UI thread, and shows the ones not excluded yet.</summary>
    public async Task LoadRunningAsync()
    {
        if (_demo)
        {
            return;
        }
        _allRunning = await Task.Run(ReadRunning);
        // An app listed without its file (typed by name, or from an older list) gets the file once it is seen
        // running: the file is where its icon comes from.
        for (var i = 0; i < Apps.Count; i++)
        {
            var row = Apps[i];
            if (!row.Path.IsNullOrEmpty())
            {
                continue;
            }
            var running = _allRunning.FirstOrDefault(r => r.Path != null && string.Equals(r.Process, row.Process, StringComparison.OrdinalIgnoreCase));
            if (running != null)
            {
                Apps[i] = new ExcludedAppRow
                {
                    Name = row.Name,
                    Process = row.Process,
                    Path = running.Path,
                    Enabled = row.Enabled,
                    InProxyMode = row.InProxyMode,
                    InTunMode = row.InTunMode,
                };
            }
        }
        ApplyFilter(_filter);
    }

    public void ApplyFilter(string? text)
    {
        _filter = text?.Trim() ?? string.Empty;
        RunningApps.Clear();
        foreach (var item in _allRunning)
        {
            if (IsExcluded(item.Process))
            {
                continue;
            }
            if (_filter.Length > 0
                && !item.Name.Contains(_filter, StringComparison.OrdinalIgnoreCase)
                && !item.Process.Contains(_filter, StringComparison.OrdinalIgnoreCase))
            {
                continue;
            }
            RunningApps.Add(item);
        }
    }

    public bool AddRunning(RunningAppItem? item)
    {
        if (item == null || IsExcluded(item.Process))
        {
            return false;
        }
        Apps.Add(new ExcludedAppRow { Name = item.Name, Process = item.Process, Path = item.Path });
        ApplyFilter(_filter);
        return true;
    }

    /// <summary>Adds a program chosen by its file. Returns false when it is not a usable file or is already listed.</summary>
    public bool AddPath(string? path)
    {
        if (path.IsNullOrEmpty())
        {
            return false;
        }
        var process = System.IO.Path.GetFileName(path);
        if (process.IsNullOrEmpty() || IsExcluded(process))
        {
            return false;
        }
        Apps.Add(new ExcludedAppRow { Name = FriendlyName(path, process), Process = process, Path = path });
        ApplyFilter(_filter);
        return true;
    }

    public void Remove(ExcludedAppRow? row)
    {
        if (row != null && Apps.Remove(row))
        {
            ApplyFilter(_filter);
        }
    }

    private bool IsExcluded(string process)
    {
        return Apps.Any(a => string.Equals(a.Process, process, StringComparison.OrdinalIgnoreCase));
    }

    /// <summary>The line above the title: how many apps are on the list, and whether the list is in use.</summary>
    public string CountText
    {
        get
        {
            var count = Apps.Count;
            var apps = count == 1 ? "1 APP" : $"{count} APPS";
            return Enabled ? $"{apps} EXCLUDED" : $"{apps} ON THE LIST, EXCLUSIONS OFF";
        }
    }

    /// <summary>Where a listed app is excluded: through the system proxy, in the tunnel, or both.</summary>
    public void SetMode(ExcludedAppRow? row, bool proxy, bool tun)
    {
        var index = row == null ? -1 : Apps.IndexOf(row);
        if (index < 0 || (!proxy && !tun))
        {
            return;
        }
        Apps[index] = new ExcludedAppRow
        {
            Name = row.Name,
            Process = row.Process,
            Path = row.Path,
            Enabled = row.Enabled,
            InProxyMode = proxy,
            InTunMode = tun,
        };
    }

    /// <summary>Writes the list to the settings file. True when it was written.</summary>
    public async Task<bool> SaveAsync()
    {
        Store();
        return await ConfigTextHandler.SaveConfig() == 0;
    }

    private async Task SaveSettingAsync()
    {
        Store();

        if (await ConfigTextHandler.SaveConfig() == 0)
        {
            RequestClose?.Invoke(this, EventArgs.Empty);
        }
        else
        {
            NoticeManager.Instance.Enqueue(ResUI.OperationFailed);
        }
    }

    private void Store()
    {
        _config.ExcludedAppsItem = new ExcludedAppsItem
        {
            Enabled = Enabled,
            Apps = Apps.Select(a => new ExcludedApp
            {
                Name = a.Name,
                Process = a.Process,
                Path = a.Path,
                Enabled = a.Enabled,
                InProxyMode = a.InProxyMode,
                InTunMode = a.InTunMode,
            }).ToList(),
        };
    }

    private static List<RunningAppItem> ReadRunning()
    {
        var map = new Dictionary<string, RunningAppItem>(StringComparer.OrdinalIgnoreCase);
        var self = Environment.ProcessId;
        foreach (var process in System.Diagnostics.Process.GetProcesses())
        {
            try
            {
                if (process.Id == self || process.ProcessName.IsNullOrEmpty())
                {
                    continue;
                }
                var exe = Utils.GetExeName(process.ProcessName);
                if (!map.TryGetValue(exe, out var item))
                {
                    item = new RunningAppItem { Process = exe, Name = process.ProcessName };
                    map[exe] = item;
                }
                if (item.Path == null)
                {
                    try
                    {
                        // Fails for system and elevated processes; the name alone is enough to exclude them.
                        item.Path = process.MainModule?.FileName;
                    }
                    catch
                    {
                    }
                    if (item.Path != null)
                    {
                        item.Name = FriendlyName(item.Path, process.ProcessName);
                    }
                }
                if (!item.HasWindow && process.MainWindowHandle != IntPtr.Zero)
                {
                    item.HasWindow = true;
                }
            }
            catch
            {
            }
            finally
            {
                process.Dispose();
            }
        }

        return map.Values
            .OrderByDescending(i => i.HasWindow)
            .ThenBy(i => i.Name, StringComparer.OrdinalIgnoreCase)
            .ToList();
    }

    private static string FriendlyName(string path, string fallback)
    {
        try
        {
            var description = FileVersionInfo.GetVersionInfo(path).FileDescription;
            if (!description.IsNullOrEmpty())
            {
                return description.Trim();
            }
        }
        catch
        {
        }
        return fallback;
    }
}
