namespace ServiceLib.Handler.Fmt;

/// <summary>
/// v2pher: SSH servers as links: ssh://user:password@host:port#name. A private key is never put in a link.
/// </summary>
public class SshFmt : BaseFmt
{
    public static ProfileItem? Resolve(string str, out string msg)
    {
        msg = ResUI.ConfigurationFormatIncorrect;

        var parsedUrl = Utils.TryUri(str);
        if (parsedUrl == null)
        {
            return null;
        }

        ProfileItem item = new()
        {
            ConfigType = EConfigType.SSH,
            Remarks = parsedUrl.GetComponents(UriComponents.Fragment, UriFormat.Unescaped),
            Address = parsedUrl.IdnHost,
            Port = parsedUrl.Port == -1 ? 22 : parsedUrl.Port,
        };

        // Split before decoding: ToUri percent-encodes a ':' inside the user name or password.
        var rawUserInfo = parsedUrl.UserInfo;
        if (rawUserInfo.Contains(':'))
        {
            var split = rawUserInfo.Split(':', 2);
            item.Username = Utils.UrlDecode(split[0]);
            item.Password = Utils.UrlDecode(split[1]);
        }
        else
        {
            item.Username = Utils.UrlDecode(rawUserInfo);
        }
        if (item.Username.IsNullOrEmpty())
        {
            return null;
        }
        return item;
    }

    public static string? ToUri(ProfileItem? item)
    {
        if (item == null)
        {
            return null;
        }
        var remark = item.Remarks.IsNotEmpty() ? "#" + Utils.UrlEncode(item.Remarks) : string.Empty;
        var userInfo = item.Password.IsNotEmpty()
            ? $"{Utils.UrlEncode(item.Username)}:{Utils.UrlEncode(item.Password)}"
            : Utils.UrlEncode(item.Username);
        return $"{Global.ProtocolShares[EConfigType.SSH]}{userInfo}@{GetIpv6(item.Address)}:{item.Port}{remark}";
    }
}
