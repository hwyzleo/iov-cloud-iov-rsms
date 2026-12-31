package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.AckPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.DeliveryRetryPolicy;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 逐目标（客户端平台实例）投递服务：目标之间完全隔离，单目标失败不影响其它目标。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryService {

    private final DeliveryRepository deliveryRepository;
    private final MessageRepository messageRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final PlatformAdapterRegistry adapterRegistry;

    public List<TargetDelivery> deliverInitial(GbMessage message, List<ClientPlatform> targets) {
        List<TargetDelivery> results = new ArrayList<>();
        if (targets == null || targets.isEmpty()) {
            return results;
        }
        for (ClientPlatform client : targets) {
            try {
                String targetId = String.valueOf(client.getId());
                String key = deliveryKey(message.getMessageId(), targetId, "INITIAL", null);
                TargetDelivery delivery = deliveryRepository.findByDeliveryKey(key).orElseGet(() -> {
                    ServerPlatform server = serverPlatformRepository.findByCode(client.getServerPlatformCode()).orElse(null);
                    TargetDelivery created = TargetDelivery.builder()
                            .deliveryId(IdGenerator.next("DLV"))
                            .deliveryKey(key)
                            .messageId(message.getMessageId())
                            .targetId(targetId)
                            .targetName(client.getHostname() != null ? client.getHostname()
                                    : (server != null ? server.getName() : client.getUniqueCode()))
                            .vin(message.getVin())
                            .deliveryKind("INITIAL")
                            .status(DeliveryStatus.PENDING.name())
                            .retryCount(0)
                            .maxRetry(DeliveryRetryPolicy.DEFAULT_MAX_RETRY)
                            .acked(false)
                            .traceId(traceIdOf(message))
                            .createTime(Instant.now())
                            .updateTime(Instant.now())
                            .build();
                    deliveryRepository.insert(created);
                    return created;
                });
                results.add(dispatch(delivery, message, client));
            } catch (RuntimeException e) {
                log.warn("目标投递初始化失败（隔离继续其它目标）: messageId={}, clientPlatformId={}, error={}",
                        message.getMessageId(), client == null ? null : client.getId(),
                        e.getClass().getSimpleName());
            }
        }
        return results;
    }

    public TargetDelivery deliverResend(GbMessage message, ClientPlatform client, ServerPlatform server, ResendTask task) {
        String targetId = String.valueOf(client.getId());
        String key = deliveryKey(message.getMessageId(), targetId, "RESEND", task.getTaskId());
        TargetDelivery delivery = deliveryRepository.findByDeliveryKey(key).orElseGet(() -> {
            TargetDelivery created = TargetDelivery.builder()
                    .deliveryId(IdGenerator.next("DLV"))
                    .deliveryKey(key)
                    .messageId(message.getMessageId())
                    .resendTaskId(task.getTaskId())
                    .targetId(targetId)
                    .targetName(client.getHostname() != null ? client.getHostname()
                            : (server != null ? server.getName() : client.getUniqueCode()))
                    .vin(message.getVin())
                    .deliveryKind("RESEND")
                    .status(DeliveryStatus.PENDING.name())
                    .retryCount(0)
                    .maxRetry(DeliveryRetryPolicy.DEFAULT_MAX_RETRY)
                    .acked(false)
                    .traceId(traceIdOf(message))
                    .createTime(Instant.now())
                    .updateTime(Instant.now())
                    .build();
            deliveryRepository.insert(created);
            return created;
        });
        return dispatchWithServer(delivery, message, client, server);
    }

    public TargetDelivery dispatch(TargetDelivery delivery, GbMessage message, ClientPlatform client) {
        ServerPlatform server = serverPlatformRepository.findByCode(client.getServerPlatformCode()).orElse(null);
        return dispatchWithServer(delivery, message, client, server);
    }

    private TargetDelivery dispatchWithServer(TargetDelivery delivery, GbMessage message, ClientPlatform client,
                                              ServerPlatform server) {
        Instant now = Instant.now();
        delivery.setStatus(DeliveryStatus.SENDING.name());
        delivery.setLastAttemptTime(now);
        delivery.setUpdateTime(now);
        deliveryRepository.update(delivery);

        AdapterDeliveryResult result;
        try {
            if (server == null) {
                result = AdapterDeliveryResult.failed("SERVER_PLATFORM_MISSING",
                        "客户端平台绑定的服务端平台不存在: " + client.getServerPlatformCode(), false);
            } else {
                PlatformAdapter adapter = adapterRegistry.select(client, server);
                DeliveryContext context = DeliveryContext.builder()
                        .message(message)
                        .clientPlatform(client)
                        .serverPlatform(server)
                        .traceId(delivery.getTraceId() == null ? traceIdOf(message) : delivery.getTraceId())
                        .deliveryKind(delivery.getDeliveryKind())
                        .resendTaskId(delivery.getResendTaskId())
                        .build();
                result = adapter.deliver(client, server, context);
            }
        } catch (RuntimeException e) {
            result = AdapterDeliveryResult.failed("DELIVERY_FAILED",
                    "适配器调用异常: " + e.getClass().getSimpleName(), true);
        }
        ProtocolVersion version = ProtocolVersion.fromCode(message.getProtocolVersion()).orElse(null);
        DeliveryStatus status = AckPolicy.resolveStatus(version, result);
        String errorCode = AckPolicy.resolveErrorCode(version, result, status);
        delivery.setStatus(status.name());
        delivery.setClientPlatformId(client.getId());
        delivery.setClientPlatformCode(client.getUniqueCode());
        delivery.setUniqueCode(client.getUniqueCode());
        delivery.setServerPlatformCode(client.getServerPlatformCode());
        delivery.setServerPlatformName(server == null ? null : server.getName());
        delivery.setAcked(status == DeliveryStatus.ACKED);
        delivery.setAckCode(result == null ? null : result.getAckCode());
        delivery.setErrorCode(errorCode);
        delivery.setErrorMessage(errorCode == null ? null
                : (result == null ? null : result.getErrorMessage() != null ? result.getErrorMessage() : errorCode));
        if (result != null && result.isTransportSent()) {
            delivery.setSentTime(now);
        }
        if (status == DeliveryStatus.ACKED) {
            delivery.setAckTime(now);
        }
        if (status == DeliveryStatus.FAILED || status == DeliveryStatus.UNKNOWN) {
            int retryCount = (delivery.getRetryCount() == null ? 0 : delivery.getRetryCount()) + 1;
            delivery.setRetryCount(retryCount);
            int maxRetry = delivery.getMaxRetry() == null ? DeliveryRetryPolicy.DEFAULT_MAX_RETRY : delivery.getMaxRetry();
            boolean canRetry = result != null && result.isRetryable() && retryCount < maxRetry;
            delivery.setNextRetryTime(canRetry ? DeliveryRetryPolicy.nextRetryTime(now, retryCount) : null);
        } else {
            delivery.setNextRetryTime(null);
        }
        delivery.setUpdateTime(now);
        deliveryRepository.update(delivery);
        return delivery;
    }

    public int retryDue(int limit) {
        Instant now = Instant.now();
        List<TargetDelivery> due = deliveryRepository.listDueRetries(now, limit);
        int attempted = 0;
        for (TargetDelivery delivery : due) {
            try {
                if (delivery.getRetryCount() != null && delivery.getMaxRetry() != null
                        && delivery.getRetryCount() >= delivery.getMaxRetry()) {
                    continue;
                }
                GbMessage message = messageRepository.findByMessageId(delivery.getMessageId()).orElse(null);
                ClientPlatform client = null;
                try {
                    client = clientPlatformRepository.findById(Long.parseLong(delivery.getTargetId())).orElse(null);
                } catch (NumberFormatException ignored) {
                    // 旧 target_id 非 numeric 时视为目标不存在
                }
                if (message == null || client == null) {
                    delivery.setStatus(DeliveryStatus.FAILED.name());
                    delivery.setErrorCode(message == null ? "MESSAGE_MISSING" : "TARGET_MISSING");
                    delivery.setErrorMessage(message == null ? "关联报文不存在" : "目标客户端平台实例不存在");
                    delivery.setNextRetryTime(null);
                    delivery.setUpdateTime(Instant.now());
                    deliveryRepository.update(delivery);
                    continue;
                }
                dispatch(delivery, message, client);
                attempted++;
            } catch (RuntimeException e) {
                log.warn("投递重试失败（隔离继续）: deliveryId={}", delivery.getDeliveryId());
            }
        }
        return attempted;
    }

    public String deliveryKey(String messageId, String targetId, String kind, String resendTaskId) {
        return messageId + ":" + targetId + ":" + kind + ":" + (resendTaskId == null ? "0" : resendTaskId);
    }

    public String traceIdOf(GbMessage message) {
        if (message == null) return null;
        if (message.getTraceId() != null && !message.getTraceId().isBlank()) return message.getTraceId();
        if (message.getSourceMessageId() != null && !message.getSourceMessageId().isBlank()) return message.getSourceMessageId();
        return message.getMessageId();
    }
}
