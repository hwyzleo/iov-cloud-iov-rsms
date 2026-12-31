package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * HTTP 适配器（可选/联调用）：不解析/不修改 GB/T payload，仅按原字节 POST；
 * 仅当响应头 X-RSMS-Ack-Code 明确给出应答码时视为收到协议应答。
 */
@Component
public class HttpPlatformAdapter implements PlatformAdapter {

    @Override
    public String name() {
        return "HTTP";
    }

    @Override
    public boolean supports(ClientPlatform client, ServerPlatform server) {
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        return "HTTP".equalsIgnoreCase(PlatformMappingJson.str(mapping, "adapter", ""));
    }

    private String endpoint(ServerPlatform server, ClientPlatform client) {
        if (server == null) return null;
        if (StringUtils.hasText(server.getUrl())) return server.getUrl();
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        return PlatformMappingJson.str(mapping, "endpointUrl", null);
    }

    @Override
    public ConnectivityResult testConnectivity(ClientPlatform client, ServerPlatform server) {
        Instant now = Instant.now();
        String url = endpoint(server, client);
        if (!StringUtils.hasText(url)) {
            return ConnectivityResult.builder().success(false)
                    .message("连通性测试失败: 服务端平台 url 未配置").testedAt(now).build();
        }
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            boolean ok = response.statusCode() >= 200 && response.statusCode() < 400;
            return ConnectivityResult.builder().success(ok)
                    .message(ok ? "HTTP 连通性测试成功, status=" + response.statusCode()
                            : "HTTP 连通性测试失败, status=" + response.statusCode())
                    .testedAt(now).build();
        } catch (Exception e) {
            return ConnectivityResult.builder().success(false)
                    .message("HTTP 连通性测试异常: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                    .testedAt(now).build();
        }
    }

    @Override
    public AdapterDeliveryResult deliver(ClientPlatform client, ServerPlatform server, DeliveryContext context) {
        String url = endpoint(server, client);
        if (!StringUtils.hasText(url)) {
            return AdapterDeliveryResult.failed("ENDPOINT_MISSING", "服务端平台 url 未配置", true);
        }
        try {
            HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/octet-stream")
                    .header("X-RSMS-VIN", context.getMessage().getVin() == null ? "" : context.getMessage().getVin())
                    .header("X-RSMS-Message-Id", context.getMessage().getMessageId())
                    .header("X-RSMS-Trace-Id", context.getTraceId() == null ? "" : context.getTraceId())
                    .header("X-RSMS-Unique-Code", client.getUniqueCode() == null ? "" : client.getUniqueCode())
                    .POST(HttpRequest.BodyPublishers.ofByteArray(context.getMessage().getRawPayload()));
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                String ackHeader = response.headers().firstValue("X-RSMS-Ack-Code").orElse(null);
                if (StringUtils.hasText(ackHeader)) {
                    int ackCode = ackHeader.trim().toLowerCase().startsWith("0x")
                            ? Integer.parseInt(ackHeader.trim().substring(2), 16)
                            : Integer.parseInt(ackHeader.trim());
                    return AdapterDeliveryResult.acked(ackCode);
                }
                return AdapterDeliveryResult.sentNoAck();
            }
            if (response.statusCode() >= 400 && response.statusCode() < 500) {
                return AdapterDeliveryResult.rejected(response.statusCode(), "HTTP 平台拒绝: status=" + response.statusCode());
            }
            return AdapterDeliveryResult.failed("HTTP_STATUS_" + response.statusCode(),
                    "HTTP 平台错误: status=" + response.statusCode(), true);
        } catch (Exception e) {
            return AdapterDeliveryResult.unknown("HTTP 投递异常: " + e.getClass().getSimpleName(), true);
        }
    }
}
