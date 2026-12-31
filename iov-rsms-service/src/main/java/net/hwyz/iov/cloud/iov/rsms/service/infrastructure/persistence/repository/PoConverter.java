package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import org.springframework.beans.BeanUtils;

import java.util.function.Supplier;

final class PoConverter {
    private PoConverter() {
    }

    static <S, T> T copy(S source, Supplier<T> targetSupplier) {
        if (source == null) {
            return null;
        }
        T target = targetSupplier.get();
        BeanUtils.copyProperties(source, target);
        return target;
    }
}
