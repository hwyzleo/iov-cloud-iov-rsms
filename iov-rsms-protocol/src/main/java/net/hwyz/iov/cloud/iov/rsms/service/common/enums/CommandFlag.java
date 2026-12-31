package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/**
 * 命令标识（2025 表3/表B.2，2016 表3/表B.2）。
 *
 * @author hwyz_leo
 */
public enum CommandFlag {
    VEHICLE_LOGIN(0x01, "车辆登入", "LOGIN"),
    REALTIME(0x02, "实时信息上报", "REALTIME"),
    RESEND(0x03, "补发信息上报", "RESEND"),
    VEHICLE_LOGOUT(0x04, "车辆登出", "LOGOUT"),
    PLATFORM_LOGIN(0x05, "平台登入", "PLATFORM_LOGIN"),
    PLATFORM_LOGOUT(0x06, "平台登出", "PLATFORM_LOGOUT"),
    HEARTBEAT(0x07, "心跳", "HEARTBEAT"),
    TIME_SYNC(0x08, "终端校时", "TIME_SYNC"),
    ACTIVATION(0x09, "激活", "ACTIVATION"),
    ACTIVATION_ACK(0x0A, "激活应答", "ACTIVATION_ACK"),
    KEY_EXCHANGE(0x0B, "数据单元加密密钥交换", "KEY_EXCHANGE"),
    QUERY(0x80, "查询命令", "QUERY"),
    SETTING(0x81, "设置命令", "SETTING"),
    CONTROL(0x82, "车载终端控制命令", "CONTROL"),
    CUSTOM(0xC0, "平台交换自定义数据", "CUSTOM"),
    UNKNOWN(-1, "未知", "UNKNOWN");

    private final int code;
    private final String name;
    private final String type;

    CommandFlag(int code, String name, String type) {
        this.code = code;
        this.name = name;
        this.type = type;
    }

    public int getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getType() {
        return type;
    }

    public static CommandFlag fromCode(int code) {
        for (CommandFlag value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        if (code >= 0xC0 && code <= 0xFE) {
            return CUSTOM;
        }
        return UNKNOWN;
    }

    public static boolean isSupported2025(int code) {
        return code == 0x01 || code == 0x02 || code == 0x03 || code == 0x04 || code == 0x05
                || code == 0x06 || code == 0x07 || code == 0x08 || code == 0x09 || code == 0x0A
                || code == 0x0B || code == 0x80 || code == 0x81 || code == 0x82
                || (code >= 0xC0 && code <= 0xFE);
    }

    public static boolean isSupported2016(int code) {
        return code == 0x01 || code == 0x02 || code == 0x03 || code == 0x04 || code == 0x05
                || code == 0x06 || code == 0x07 || code == 0x08 || code == 0x80 || code == 0x81
                || code == 0x82 || (code >= 0xC0 && code <= 0xFE);
    }
}
