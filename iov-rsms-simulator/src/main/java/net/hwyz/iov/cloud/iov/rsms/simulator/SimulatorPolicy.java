package net.hwyz.iov.cloud.iov.rsms.simulator;

public enum SimulatorPolicy {
    SUCCESS,
    ERROR,
    VIN_DUPLICATE,
    NO_RESPONSE,
    INVALID_ACK,
    DELAY,
    REJECT,
    RATE_LIMIT,
    DISCONNECT,
    IGNORE
}
