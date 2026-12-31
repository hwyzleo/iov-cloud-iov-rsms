package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FrameProcessResult {
    @Builder.Default
    private List<byte[]> responses = new ArrayList<>();
    private long delayMs;
    private boolean closeConnection;
    private SimFrameRecord record;
}
