package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ResendTaskQuery;

import java.util.List;
import java.util.Optional;

public interface ResendRepository {
    void insertTask(ResendTask task);

    void updateTask(ResendTask task);

    Optional<ResendTask> findByTaskId(String taskId);

    PageSlice<ResendTask> pageTasks(ResendTaskQuery query);

    void insertItem(ResendTaskItem item);

    void updateItem(ResendTaskItem item);

    List<ResendTaskItem> listItemsByTaskId(String taskId);

    List<ResendTaskItem> listItemsByMessageId(String messageId);

    List<ResendTask> listAllTasks();

    long countByStatus(String status);
}
