namespace ServiceLib.Models.Entities;

public class ServerStatItem
{
    [PrimaryKey]
    public string IndexId { get; set; }

    public long TotalUp { get; set; }

    public long TotalDown { get; set; }

    public long TodayUp { get; set; }

    public long TodayDown { get; set; }

    public long DateNow { get; set; }

    /// <summary>v2pher: how long the switch has been on with this server, in seconds.</summary>
    public long ConnectedSeconds { get; set; }
}
