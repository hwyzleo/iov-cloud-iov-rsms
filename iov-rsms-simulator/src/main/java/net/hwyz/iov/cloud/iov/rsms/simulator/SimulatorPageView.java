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
public class SimulatorPageView<T> {
    @Builder.Default
    private List<T> records = new ArrayList<>();
    private long total;
    private int pageNum;
    private int pageSize;
}
