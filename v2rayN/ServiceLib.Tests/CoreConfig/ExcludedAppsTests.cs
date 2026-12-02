namespace ServiceLib.Tests.CoreConfig;

public class ExcludedAppsTests
{
    private static ExcludedAppsItem Apps() => new()
    {
        Enabled = true,
        Apps =
        [
            new() { Name = "Both", Process = "both.exe" },
            new() { Name = "ProxyOnly", Process = "proxyonly.exe", InTunMode = false },
            new() { Name = "TunOnly", Process = "tunonly.exe", InProxyMode = false },
            new() { Name = "Off", Process = "off.exe", Enabled = false },
        ],
    };

    private static bool Has(List<string>? list, string value) => list != null && list.Contains(value);

    [Test]
    public async Task Build_ShouldSplitAppsByMode()
    {
        var lists = ExcludedAppsRuleBuilder.Build(Apps());

        await string.Join(",", lists.Both).Should().BeEqualTo("both.exe");
        await string.Join(",", lists.ProxyOnly).Should().BeEqualTo("proxyonly.exe");
        await string.Join(",", lists.TunOnly).Should().BeEqualTo("tunonly.exe");
    }

    [Test]
    public async Task Build_ShouldBeEmpty_WhenSwitchedOffOrMissing()
    {
        var item = Apps();
        item.Enabled = false;

        await ExcludedAppsRuleBuilder.Build(item).IsEmpty.Should().BeTrue();
        await ExcludedAppsRuleBuilder.Build(null).IsEmpty.Should().BeTrue();
    }

    [Test]
    public async Task Xray_ProxyMode_ShouldRouteExcludedAppsDirect()
    {
        var config = CoreConfigTestFactory.CreateConfig(ECoreType.Xray);
        config.ExcludedAppsItem = Apps();
        CoreConfigTestFactory.BindAppManagerConfig(config);
        var node = CoreConfigTestFactory.CreateVmessNode(ECoreType.Xray);
        var context = CoreConfigTestFactory.CreateContext(config, node, ECoreType.Xray);

        var result = new CoreConfigV2rayService(context).GenerateClientConfigContent();

        await result.Success.Should().BeTrue();
        var rules = JsonUtils.Deserialize<V2rayConfig>(result.Data!.ToString())!.routing.rules;

        await rules.Any(r => r.outboundTag == Global.DirectTag && Has(r.process, "both.exe") && r.inboundTag == null).Should().BeTrue();
        await rules.Any(r => r.outboundTag == Global.DirectTag && Has(r.process, "proxyonly.exe")
            && Has(r.inboundTag, nameof(EInboundProtocol.socks))).Should().BeTrue();
        // TUN is off: a TUN-only app must not be excluded, and a switched-off app never is.
        await rules.Any(r => Has(r.process, "tunonly.exe")).Should().BeFalse();
        await rules.Any(r => Has(r.process, "off.exe")).Should().BeFalse();
    }

    [Test]
    public async Task Xray_TunMode_ShouldLimitTunOnlyAppsToTheTunInbound()
    {
        var config = CoreConfigTestFactory.CreateConfigWithTun(ECoreType.Xray, enableIPv6Address: false);
        config.ExcludedAppsItem = Apps();
        CoreConfigTestFactory.BindAppManagerConfig(config);
        var node = CoreConfigTestFactory.CreateVmessNode(ECoreType.Xray);
        var context = CoreConfigTestFactory.CreateContext(config, node, ECoreType.Xray);

        var result = new CoreConfigV2rayService(context).GenerateClientConfigContent();

        await result.Success.Should().BeTrue();
        var rules = JsonUtils.Deserialize<V2rayConfig>(result.Data!.ToString())!.routing.rules;

        await rules.Any(r => r.outboundTag == Global.DirectTag && Has(r.process, "tunonly.exe")
            && Has(r.inboundTag, ExcludedAppsRuleBuilder.TunInboundTag)).Should().BeTrue();
        await rules.Any(r => r.outboundTag == Global.DirectTag && Has(r.process, "both.exe")).Should().BeTrue();
    }

    [Test]
    public async Task Singbox_TunMode_ShouldRouteExcludedAppsDirect()
    {
        var config = CoreConfigTestFactory.CreateConfigWithTun(ECoreType.sing_box, enableIPv6Address: false);
        config.ExcludedAppsItem = Apps();
        CoreConfigTestFactory.BindAppManagerConfig(config);
        var node = CoreConfigTestFactory.CreateSocksNode(ECoreType.sing_box);
        var context = CoreConfigTestFactory.CreateContext(config, node, ECoreType.sing_box);

        var result = new CoreConfigSingboxService(context).GenerateClientConfigContent();

        await result.Success.Should().BeTrue();
        var rules = JsonUtils.Deserialize<SingboxConfig>(result.Data!.ToString())!.route.rules;

        await rules.Any(r => r.outbound == Global.DirectTag && Has(r.process_name, "both.exe") && r.inbound == null).Should().BeTrue();
        await rules.Any(r => r.outbound == Global.DirectTag && Has(r.process_name, "proxyonly.exe")
            && Has(r.inbound, nameof(EInboundProtocol.socks))).Should().BeTrue();
        await rules.Any(r => r.outbound == Global.DirectTag && Has(r.process_name, "tunonly.exe")
            && Has(r.inbound, ExcludedAppsRuleBuilder.TunInboundTag)).Should().BeTrue();
    }
}
