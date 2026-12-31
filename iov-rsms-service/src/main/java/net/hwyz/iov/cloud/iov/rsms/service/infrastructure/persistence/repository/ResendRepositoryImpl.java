package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ResendTaskQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ResendTaskItemMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ResendTaskMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ResendTaskItemPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ResendTaskPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ResendRepositoryImpl implements ResendRepository {

    private final ResendTaskMapper taskMapper;
    private final ResendTaskItemMapper itemMapper;

    @Override
    public void insertTask(ResendTask task) {
        ResendTaskPo po = PoConverter.copy(task, ResendTaskPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getCreatedAt() == null) po.setCreatedAt(now);
        taskMapper.insert(po);
    }

    @Override
    public void updateTask(ResendTask task) {
        ResendTaskPo po = PoConverter.copy(task, ResendTaskPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        taskMapper.update(po, new UpdateWrapper<ResendTaskPo>().eq("task_id", task.getTaskId()));
    }

    @Override
    public Optional<ResendTask> findByTaskId(String taskId) {
        return Optional.ofNullable(taskMapper.selectOne(new QueryWrapper<ResendTaskPo>().eq("task_id", taskId)))
                .map(po -> PoConverter.copy(po, ResendTask::new));
    }

    @Override
    public PageSlice<ResendTask> pageTasks(ResendTaskQuery query) {
        QueryWrapper<ResendTaskPo> wrapper = conditions(query);
        long total = taskMapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("created_at").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<ResendTask> records = taskMapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, ResendTask::new)).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public void insertItem(ResendTaskItem item) {
        ResendTaskItemPo po = PoConverter.copy(item, ResendTaskItemPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getAttempts() == null) po.setAttempts(0);
        if (po.getResendable() == null) po.setResendable(true);
        itemMapper.insert(po);
    }

    @Override
    public void updateItem(ResendTaskItem item) {
        ResendTaskItemPo po = PoConverter.copy(item, ResendTaskItemPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        itemMapper.update(po, new UpdateWrapper<ResendTaskItemPo>().eq("id", item.getId()));
    }

    @Override
    public List<ResendTaskItem> listItemsByTaskId(String taskId) {
        return itemMapper.selectList(new QueryWrapper<ResendTaskItemPo>()
                        .eq("task_id", taskId).orderByAsc("id")).stream()
                .map(po -> PoConverter.copy(po, ResendTaskItem::new)).collect(Collectors.toList());
    }

    @Override
    public List<ResendTaskItem> listItemsByMessageId(String messageId) {
        return itemMapper.selectList(new QueryWrapper<ResendTaskItemPo>()
                        .eq("message_id", messageId).orderByDesc("id")).stream()
                .map(po -> PoConverter.copy(po, ResendTaskItem::new)).collect(Collectors.toList());
    }

    @Override
    public List<ResendTask> listAllTasks() {
        return taskMapper.selectList(new QueryWrapper<>()).stream()
                .map(po -> PoConverter.copy(po, ResendTask::new)).collect(Collectors.toList());
    }

    @Override
    public long countByStatus(String status) {
        return taskMapper.selectCount(new QueryWrapper<ResendTaskPo>().eq("status", status));
    }

    private QueryWrapper<ResendTaskPo> conditions(ResendTaskQuery query) {
        QueryWrapper<ResendTaskPo> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(query.getVin())) wrapper.eq("vin", query.getVin().trim());
        if (StringUtils.hasText(query.getStatus())) wrapper.eq("status", query.getStatus().trim());
        if (StringUtils.hasText(query.getTargetId())) {
            wrapper.apply("EXISTS (SELECT 1 FROM rsms_resend_task_item i WHERE i.task_id = rsms_resend_task.task_id"
                    + " AND i.target_id = {0})", query.getTargetId().trim());
        }
        return wrapper;
    }
}
