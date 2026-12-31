package net.hwyz.iov.cloud.iov.rsms.api.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一分页视图（共享契约：records/total/pageNum/pageSize）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PageView<T> {
    @Builder.Default
    private List<T> records = new ArrayList<>();
    private long total;
    private int pageNum;
    private int pageSize;
}
