package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PageSlice<T> {
    private List<T> records;
    private long total;
}
