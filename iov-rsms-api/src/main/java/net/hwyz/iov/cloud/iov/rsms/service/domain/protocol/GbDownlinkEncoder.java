package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;

/**
 * GB/T 32960.3 下行命令数据单元编码（按 2025/2016 版本隔离）。
 * <ul>
 *   <li>0x80 参数查询：2025 附录B B.3.5.7 表B.5（2016 B.3.5.4 表B.9）：时间6+参数总数1+参数ID[N]</li>
 *   <li>0x81 参数设置：2025 表B.9（2016 表B.13）：时间6+参数总数1+参数项（ID1+参数值）</li>
 *   <li>0x82 车载终端控制：2025 表B.10（2016 表B.14）：时间6+命令ID1+命令参数（可变长）</li>
 *   <li>0x0A 激活应答：2025 表B.4：激活状态1+信息1（2016 无 0x0A 命令）</li>
 *   <li>0x0B 密钥交换：2025 7.6 表31：密钥类型1+密钥长度2+密钥N+启用时间6+失效时间6（2016 无）</li>
 * </ul>
 */
public final class GbDownlinkEncoder {

    private GbDownlinkEncoder() {
    }

    public record ParamSetting(int parameterId, byte[] rawValue) {
    }

    public static byte[] queryData(Instant time, List<Integer> parameterIds) {
        if (parameterIds == null || parameterIds.size() > 252) {
            throw new IllegalArgumentException("参数总数必须为 0~252（表B.5/B.9）");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Gb32960Encoder.time6(time));
        out.write(parameterIds.size() & 0xFF);
        for (Integer id : parameterIds) {
            if (id == null || id < 0 || id > 0xFE) {
                throw new IllegalArgumentException("参数ID 非法: " + id);
            }
            out.write(id & 0xFF);
        }
        return out.toByteArray();
    }

    public static byte[] settingData(Instant time, List<ParamSetting> settings) {
        if (settings == null || settings.size() > 252) {
            throw new IllegalArgumentException("参数总数必须为 0~252（表B.9/B.13）");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Gb32960Encoder.time6(time));
        out.write(settings.size() & 0xFF);
        for (ParamSetting setting : settings) {
            if (setting.parameterId() == 0x07 || setting.parameterId() == 0x08) {
                throw new IllegalArgumentException("表B.8/B.9：0x07/0x08 不允许在设置命令中修改");
            }
            out.write(setting.parameterId() & 0xFF);
            out.writeBytes(setting.rawValue() == null ? new byte[0] : setting.rawValue());
        }
        return out.toByteArray();
    }

    public static byte[] controlData(Instant time, int commandId, byte[] commandParameters) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Gb32960Encoder.time6(time));
        out.write(commandId & 0xFF);
        if (commandParameters != null && commandParameters.length > 0) {
            out.writeBytes(commandParameters);
        }
        return out.toByteArray();
    }

    /** 表B.13 报警/预警命令参数：警告等级1 + 报警信息（预留可变长）。 */
    public static byte[] alarmWarningParameters(int warningLevel, byte[] alarmInfo) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(warningLevel & 0xFF);
        if (alarmInfo != null) {
            out.writeBytes(alarmInfo);
        }
        return out.toByteArray();
    }

    /** 表B.4 激活结果应答：激活状态1（0x01 成功/0x02 失败）+ 信息1（0x00 成功/0x01 芯片已激活/0x02 VIN重复）。 */
    public static byte[] activationAckData(int activationStatus, int info) {
        return new byte[]{(byte) (activationStatus & 0xFF), (byte) (info & 0xFF)};
    }

    /** 7.6 表31：密钥类型1 + 密钥长度2 + 密钥N + 启用时间6 + 失效时间6。 */
    public static byte[] keyExchangeData(int keyType, byte[] key, Instant enableTime, Instant expireTime) {
        if (keyType < 0x02 || keyType > 0x05) {
            throw new IllegalArgumentException("密钥类型必须为 0x02 RSA/0x03 AES/0x04 SM2/0x05 SM4（表31）");
        }
        byte[] keyBytes = key == null ? new byte[0] : key;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(keyType & 0xFF);
        out.writeBytes(Gb32960Encoder.u16(keyBytes.length));
        out.writeBytes(keyBytes);
        out.writeBytes(Gb32960Encoder.time6(enableTime));
        out.writeBytes(Gb32960Encoder.time6(expireTime));
        return out.toByteArray();
    }

    public static byte[] frame(ProtocolVersion version, int commandFlag, String identifier, byte[] dataUnit) {
        return Gb32960Encoder.encode(version, commandFlag, 0xFE, identifier, 0x01,
                dataUnit == null ? new byte[0] : dataUnit);
    }

    public static boolean supportsDownlink(ProtocolVersion version, int commandFlag) {
        if (commandFlag == 0x80 || commandFlag == 0x81 || commandFlag == 0x82) {
            return true;
        }
        if (version == ProtocolVersion.V2025) {
            return commandFlag == 0x0A || commandFlag == 0x0B;
        }
        return false;
    }
}
