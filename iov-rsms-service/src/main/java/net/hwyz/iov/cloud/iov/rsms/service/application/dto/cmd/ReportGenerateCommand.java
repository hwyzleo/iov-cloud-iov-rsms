package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import lombok.Data;

/**
 * 从已有数据生成国标检测报告入参（IOV-RSMS CR-006）。
 * 所有字段均可选：includeSimulator 默认 true，standardVersion 默认 GB/T 32960.4-2025，
 * timeRange 缺失时默认近 7 天（end=now, start=end-7d）。
 */
@Data
public class ReportGenerateCommand {

    public static final String DEFAULT_STANDARD_VERSION = "GB/T 32960.4-2025";

    private String vin;
    private String modelCode;
    private String protocolVersion;
    private String standardVersion = DEFAULT_STANDARD_VERSION;
    private TimeRange timeRange;
    private Boolean includeSimulator = true;

    /** 报告聚合时间范围（from/to 支持 ISO-8601 或毫秒时间戳，含端点）。 */
    @Data
    public static class TimeRange {
        private String from;
        private String to;
    }

    /** 兼容别名：与嵌套 TimeRange 语义一致。 */
    public static class ReportGenerateTimeRange extends TimeRange {
    }
}
