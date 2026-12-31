package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support;

import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;

import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class RsmsWebSupport {

    private RsmsWebSupport() {
    }

    public static <S, T> PageView<T> pageView(PageSlice<S> slice, Integer pageNum, Integer pageSize,
                                              Function<S, T> mapper) {
        int pn = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int ps = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        List<T> records = slice == null || slice.getRecords() == null ? List.of()
                : slice.getRecords().stream().map(mapper).collect(Collectors.toList());
        return PageView.<T>builder()
                .records(records)
                .total(slice == null ? 0 : slice.getTotal())
                .pageNum(pn)
                .pageSize(ps)
                .build();
    }

    public static int pageNum(Integer value) {
        return value == null || value < 1 ? 1 : value;
    }

    public static int pageSize(Integer value) {
        if (value == null || value < 1) return 20;
        return Math.min(value, 200);
    }
}
