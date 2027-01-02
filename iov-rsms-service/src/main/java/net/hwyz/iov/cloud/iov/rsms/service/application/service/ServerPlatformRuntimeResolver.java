package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientPlatformStateEnum;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformLoginHistoryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 服务端平台运行时状态派生：服务端平台是数据接收方，运行状态/连接数/最近连接/诊断由绑定客户端实例会话实时派生，
 * 不依赖 tb_server_platform 中从未更新的 run_state/connection_count/last_connected_time 列。
 */
@Service
@RequiredArgsConstructor
public class ServerPlatformRuntimeResolver {

    public static final String RUN_STATE_UNKNOWN = "UNKNOWN";
    public static final String RUN_STATE_ONLINE = "ONLINE";
    public static final String RUN_STATE_DISCONNECTED = "DISCONNECTED";
    public static final String RUN_STATE_OFFLINE = "OFFLINE";
    public static final String NO_ELIGIBLE_CLIENT = "未绑定启用客户端实例";

    private static final int MAX_ERROR_LENGTH = 200;
    private static final int MAX_TEST_MESSAGE_LENGTH = 120;

    private final ClientPlatformRepository clientPlatformRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final ClientPlatformLoginHistoryRepository loginHistoryRepository;

    /** 派生的运行时快照（仅用于响应对象覆盖，不写回数据库）。 */
    public record RuntimeSnapshot(String runState, int connectionCount, Instant lastConnectedTime,
                                  String diagnostics, int boundTotal, int eligibleCount,
                                  int onlineCount, int failedCount, String lastError) {
    }

    public RuntimeSnapshot resolve(ServerPlatform platform) {
        if (platform == null) {
            return emptySnapshot();
        }
        Map<Long, ClientPlatformState> states = new LinkedHashMap<>();
        for (ClientPlatformState state : safeList(stateRepository.listAll())) {
            if (state != null && state.getClientPlatformId() != null) {
                states.put(state.getClientPlatformId(), state);
            }
        }
        return resolve(platform, states);
    }

    public RuntimeSnapshot resolve(ServerPlatform platform, Map<Long, ClientPlatformState> statesByClientPlatformId) {
        if (platform == null) {
            return emptySnapshot();
        }
        List<ClientPlatform> bound = platform.getCode() == null ? List.of()
                : safeList(clientPlatformRepository.listByServerPlatformCode(platform.getCode()));
        int boundTotal = bound.size();
        List<ClientPlatform> eligible = new ArrayList<>();
        for (ClientPlatform client : bound) {
            if (isEligible(client)) {
                eligible.add(client);
            }
        }
        int eligibleCount = eligible.size();

        int onlineCount = 0;
        int failedCount = 0;
        Instant lastConnectedTime = null;
        List<String> stateErrors = new ArrayList<>();
        List<ClientPlatformLoginHistory> failedHistories = new ArrayList<>();
        ClientPlatform lastTestClient = null;

        for (ClientPlatform client : eligible) {
            ClientPlatformState state = statesByClientPlatformId == null || client.getId() == null
                    ? null : statesByClientPlatformId.get(client.getId());
            boolean loggedIn = state != null && ClientPlatformStateEnum.LOGGED_IN.name()
                    .equalsIgnoreCase(state.getState());
            boolean failed = false;
            if (loggedIn) {
                // 在线实例不贡献最近错误：state.last_error 可能因 saved 未清空 null 字段而残留旧错误，登录失败历史也已过期
                onlineCount++;
            } else {
                boolean hasStateError = state != null && StringUtils.hasText(state.getLastError());
                if (hasStateError) {
                    stateErrors.add(state.getLastError());
                }
                if (state != null && ClientPlatformStateEnum.FAILED.name().equalsIgnoreCase(state.getState())) {
                    failed = true;
                }
                if (state == null || !hasStateError) {
                    List<ClientPlatformLoginHistory> histories = historiesOf(client);
                    ClientPlatformLoginHistory latestFailed = latestFailed(histories);
                    if (latestFailed != null) {
                        failedHistories.add(latestFailed);
                    }
                    if (state == null) {
                        ClientPlatformLoginHistory latestHistory = latestHistories(histories);
                        failed = Boolean.FALSE.equals(client.getLastTestSuccess())
                                || (latestHistory != null && Integer.valueOf(0).equals(latestHistory.getLoginResult()));
                    }
                }
            }
            if (failed) {
                failedCount++;
            }
            if (state != null && state.getConnectedAt() != null
                    && (lastConnectedTime == null || state.getConnectedAt().isAfter(lastConnectedTime))) {
                lastConnectedTime = state.getConnectedAt();
            }
            if (client.getLastConnectedTime() != null
                    && (lastConnectedTime == null || client.getLastConnectedTime().isAfter(lastConnectedTime))) {
                lastConnectedTime = client.getLastConnectedTime();
            }
            if (StringUtils.hasText(client.getLastTestMessage())
                    && (lastTestClient == null || compareInstant(client.getLastTestTime(),
                    lastTestClient.getLastTestTime()) > 0)) {
                lastTestClient = client;
            }
        }

        String rawLastError = chooseLastError(stateErrors, failedHistories);
        String maskedLastError = maskError(rawLastError);

        String runState;
        if (eligibleCount == 0) {
            runState = RUN_STATE_UNKNOWN;
        } else if (onlineCount > 0) {
            runState = RUN_STATE_ONLINE;
        } else if (failedCount > 0) {
            runState = RUN_STATE_DISCONNECTED;
        } else {
            runState = RUN_STATE_OFFLINE;
        }

        String diagnostics = buildDiagnostics(runState, boundTotal, eligibleCount, onlineCount, failedCount,
                maskedLastError, lastConnectedTime, lastTestClient);

        return new RuntimeSnapshot(runState, onlineCount, lastConnectedTime, diagnostics, boundTotal,
                eligibleCount, onlineCount, failedCount, maskedLastError);
    }

    /** 在返回对象上覆盖派生字段，不写回数据库。 */
    public void apply(ServerPlatform platform) {
        if (platform == null) {
            return;
        }
        RuntimeSnapshot snapshot = resolve(platform);
        platform.setRunState(snapshot.runState());
        platform.setConnectionCount(snapshot.connectionCount());
        platform.setLastConnectedTime(snapshot.lastConnectedTime());
        platform.setDiagnostics(snapshot.diagnostics());
    }

    private RuntimeSnapshot emptySnapshot() {
        return new RuntimeSnapshot(RUN_STATE_UNKNOWN, 0, null,
                buildDiagnostics(RUN_STATE_UNKNOWN, 0, 0, 0, 0, null, null, null),
                0, 0, 0, 0, null);
    }

    private boolean isEligible(ClientPlatform client) {
        if (client == null || !Boolean.TRUE.equals(client.getEnable())) {
            return false;
        }
        String accessStatus = client.getAccessStatus();
        return !StringUtils.hasText(accessStatus)
                || "APPROVED".equals(accessStatus.trim().toUpperCase(Locale.ROOT));
    }

    private List<ClientPlatformLoginHistory> historiesOf(ClientPlatform client) {
        if (client.getId() == null) {
            return List.of();
        }
        return safeList(loginHistoryRepository.listByClientPlatformId(client.getId()));
    }

    private ClientPlatformLoginHistory latestHistories(List<ClientPlatformLoginHistory> histories) {
        return histories.stream().filter(Objects::nonNull)
                .max(Comparator.comparing(ClientPlatformLoginHistory::getLoginTime,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ClientPlatformLoginHistory::getId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    private ClientPlatformLoginHistory latestFailed(List<ClientPlatformLoginHistory> histories) {
        return histories.stream().filter(Objects::nonNull)
                .filter(h -> Integer.valueOf(0).equals(h.getLoginResult()))
                .max(Comparator.comparing(ClientPlatformLoginHistory::getLoginTime,
                                Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(ClientPlatformLoginHistory::getId,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
    }

    private String chooseLastError(List<String> stateErrors, List<ClientPlatformLoginHistory> failedHistories) {
        for (String error : stateErrors) {
            if (StringUtils.hasText(error)) {
                return error;
            }
        }
        String description = null;
        Instant latestTime = null;
        Long latestId = null;
        for (ClientPlatformLoginHistory history : failedHistories) {
            if (history == null || !StringUtils.hasText(history.getDescription())) {
                continue;
            }
            int cmp = compareInstant(history.getLoginTime(), latestTime);
            if (description == null || cmp > 0
                    || (cmp == 0 && compareLong(history.getId(), latestId) > 0)) {
                description = history.getDescription();
                latestTime = history.getLoginTime();
                latestId = history.getId();
            }
        }
        return description;
    }

    private String maskError(String rawError) {
        if (!StringUtils.hasText(rawError)) {
            return null;
        }
        String sanitized = SensitiveDataMasker.sanitizeText(rawError.trim());
        return truncate(sanitized, MAX_ERROR_LENGTH);
    }

    private String buildDiagnostics(String runState, int boundTotal, int eligibleCount, int onlineCount,
                                    int failedCount, String maskedLastError, Instant lastConnectedTime,
                                    ClientPlatform lastTestClient) {
        StringBuilder sb = new StringBuilder();
        sb.append("runState=").append(runState);
        sb.append(", 绑定实例数=").append(boundTotal);
        sb.append(", 启用实例数=").append(eligibleCount);
        sb.append(", 在线数=").append(onlineCount);
        sb.append(", 异常数=").append(failedCount);
        sb.append(", 最近错误=").append(maskedLastError == null ? "无" : maskedLastError);
        int unusableCount = boundTotal - eligibleCount;
        if (unusableCount > 0) {
            sb.append(", 未启用/不可用实例数=").append(unusableCount);
        }
        if (eligibleCount == 0) {
            sb.append(", ").append(NO_ELIGIBLE_CLIENT);
        } else {
            sb.append(", 最近连接时间=").append(lastConnectedTime == null ? "无" : lastConnectedTime.toString());
        }
        if (lastTestClient != null && StringUtils.hasText(lastTestClient.getLastTestMessage())) {
            String sanitized = SensitiveDataMasker.sanitizeText(lastTestClient.getLastTestMessage().trim());
            sb.append(", 最近测试=").append(truncate(sanitized, MAX_TEST_MESSAGE_LENGTH));
        }
        return sb.toString();
    }

    private static int compareInstant(Instant a, Instant b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        return a.compareTo(b);
    }

    private static int compareLong(Long a, Long b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        return a.compareTo(b);
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
