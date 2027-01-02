package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.ReportController;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportItemCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ReportAppService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("检测报告详情/编辑/删除兼容业务 reportId 与数据库数字 id")
class ReportIdLookupTest {

    private InMemoryRsmsRepositories.Report reportRepo;
    private InMemoryRsmsRepositories.ReportItem reportItemRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private ReportAppService reportAppService;

    @BeforeEach
    void setUp() {
        reportRepo = new InMemoryRsmsRepositories.Report();
        reportItemRepo = new InMemoryRsmsRepositories.ReportItem();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        AuditService auditService = new AuditService(auditRepo);
        reportAppService = new ReportAppService(reportRepo, reportItemRepo, auditService, new OpsProperties());
    }

    private ReportCommand reportCommand(String result, List<ReportItemCommand> items) {
        ReportCommand cmd = new ReportCommand();
        cmd.setStandardVersion("GB/T 32960.4-2025");
        cmd.setTestObject("TBOX");
        cmd.setModelCode("M1");
        cmd.setResult(result);
        cmd.setReportType("INTERNAL");
        cmd.setItems(items);
        return cmd;
    }

    private ReportItemCommand item(String code, String description) {
        ReportItemCommand item = new ReportItemCommand();
        item.setItemCategory("DATA_QUALITY");
        item.setItemType("MESSAGE_TOTAL");
        item.setItemCode(code);
        item.setTotalDataCount(10);
        item.setErrorDataCount(1);
        item.setTotalVehicleCount(2);
        item.setErrorVehicleCount(1);
        item.setDescription(description);
        return item;
    }

    private void insertReportWithDbId(long dbId, String reportId) {
        reportRepo.insert(InspectionReport.builder().id(dbId).reportId(reportId)
                .standardVersion("GB/T 32960.4-2025").testObject("TBOX").result("PASS")
                .reportType("INTERNAL").deleted(false).createTime(Instant.now()).updateTime(Instant.now())
                .createBy("seeder").updateBy("seeder").build());
        reportItemRepo.insert(InspectionReportItem.builder().reportId(reportId)
                .itemCategory("DATA_QUALITY").itemType("MESSAGE_TOTAL").itemCode("0x01")
                .totalDataCount(10).errorDataCount(0).rowVersion(1).rowValid(true).build());
    }

    private void assertNotFound(String code, RsmsException e) {
        assertEquals(RsmsErrorCode.NOT_FOUND, e.getErrorCode(), code);
        assertEquals("610002", e.getErrorCode().getCode(), code);
    }

    @Test
    @DisplayName("detail 同时支持业务 reportId 与 DB 数字 id，响应 id 为数字字符串、reportId 为业务编号、items 一致")
    void detailByReportIdAndDbId() throws Exception {
        InspectionReport created = reportAppService.create(
                reportCommand("PASS", List.of(item("0x01", "初始子项"))), "creator");
        assertNotNull(created.getId(), "InMemory insert 应自动分配 DB id");
        String reportId = created.getReportId();
        String dbId = String.valueOf(created.getId());
        assertTrue(reportId.startsWith("RPT"));
        assertNotEquals(reportId, dbId);

        InspectionReport byBusiness = reportAppService.detail(reportId);
        InspectionReport byDbId = reportAppService.detail(dbId);
        assertEquals(reportId, byDbId.getReportId());
        assertEquals(created.getId(), byDbId.getId());
        assertEquals(byBusiness.getReportId(), byDbId.getReportId());
        assertEquals(byBusiness.getId(), byDbId.getId());
        assertEquals(1, byDbId.getItems().size());
        assertEquals(byBusiness.getItems().size(), byDbId.getItems().size());
        assertEquals(byBusiness.getItems().get(0).getItemCode(), byDbId.getItems().get(0).getItemCode());
        assertEquals(byBusiness.getItems().get(0).getDescription(), byDbId.getItems().get(0).getDescription());
        assertEquals(reportId, byDbId.getItems().get(0).getReportId());
        assertEquals(1, byDbId.getItemCount());

        Map<String, Object> view = RsmsWebAssembler.reportView(byDbId);
        assertEquals(dbId, view.get("id"));
        assertInstanceOf(String.class, view.get("id"));
        assertEquals(reportId, view.get("reportId"));
        assertInstanceOf(List.class, view.get("items"));
        @SuppressWarnings("unchecked")
        Map<String, Object> itemView = ((List<Map<String, Object>>) view.get("items")).get(0);
        assertEquals(reportId, itemView.get("reportId"));

        // 显式设置 DB id=4 的场景同样支持两种 key
        insertReportWithDbId(4L, "RPT_DB4");
        InspectionReport explicit = reportAppService.detail("4");
        assertEquals("RPT_DB4", explicit.getReportId());
        assertEquals(4L, explicit.getId());
        assertEquals("RPT_DB4", reportAppService.detail("RPT_DB4").getReportId());
        assertEquals("4", RsmsWebAssembler.reportView(explicit).get("id"));

        ReportController controller = new ReportController(reportAppService);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/" + dbId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(dbId))
                .andExpect(jsonPath("$.data.reportId").value(reportId))
                .andExpect(jsonPath("$.data.items[0].reportId").value(reportId));
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/" + reportId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(dbId))
                .andExpect(jsonPath("$.data.reportId").value(reportId));
    }

    @Test
    @DisplayName("update 用数字 id 与 reportId 均成功，items 按业务 reportId 删除重建，审计 objectId 为业务 reportId")
    void updateByBothKeysUsesCanonicalReportId() {
        InspectionReport created = reportAppService.create(
                reportCommand("PASS", List.of(item("OLD", "旧子项"))), "creator");
        String reportId = created.getReportId();
        String dbId = String.valueOf(created.getId());

        ReportCommand updateByDbId = reportCommand("FAIL",
                List.of(item("A", "更新子项A"), item("B", "更新子项B")));
        InspectionReport updated = reportAppService.update(dbId, updateByDbId, "editor");
        assertEquals(reportId, updated.getReportId());
        assertEquals(created.getId(), updated.getId());
        assertEquals("FAIL", updated.getResult());
        assertEquals(2, updated.getItems().size());
        assertEquals(2, updated.getItemCount());
        assertTrue(updated.getItems().stream().allMatch(i -> reportId.equals(i.getReportId())));
        List<String> codes = updated.getItems().stream().map(InspectionReportItem::getItemCode)
                .collect(Collectors.toList());
        assertTrue(codes.containsAll(List.of("A", "B")));

        List<InspectionReportItem> activeItems = reportItemRepo.listByReportId(reportId);
        assertEquals(2, activeItems.size());
        assertEquals("FAIL", reportAppService.detail(reportId).getResult());
        assertEquals("FAIL", reportAppService.detail(dbId).getResult());
        assertTrue(reportItemRepo.items.stream().noneMatch(i -> dbId.equals(i.getReportId())),
                "不应写入数字 report_id 的孤儿 items");
        assertTrue(reportItemRepo.items.stream().anyMatch(i -> "OLD".equals(i.getItemCode())
                && Boolean.FALSE.equals(i.getRowValid())), "旧 items 应被软删除");
        assertEquals(reportItemRepo.items.size(), 3, "仅 1 条旧 + 2 条新，无数字 report_id 孤儿");

        AuditLog updateAudit = auditRepo.logs.stream()
                .filter(l -> "REPORT_UPDATE".equals(l.getAction()))
                .reduce((first, second) -> second).orElseThrow();
        assertEquals(reportId, updateAudit.getObjectId());
        assertTrue(auditRepo.logs.stream().noneMatch(l -> "REPORT_UPDATE".equals(l.getAction())
                && dbId.equals(l.getObjectId())));

        // 用业务 reportId 再次更新
        ReportCommand updateByReportId = reportCommand("PARTIAL", List.of(item("C", "更新子项C")));
        InspectionReport updated2 = reportAppService.update(reportId, updateByReportId, "editor2");
        assertEquals(reportId, updated2.getReportId());
        assertEquals("PARTIAL", updated2.getResult());
        assertEquals(1, updated2.getItems().size());
        assertEquals("C", updated2.getItems().get(0).getItemCode());
        assertEquals(1, reportItemRepo.listByReportId(reportId).size());
        assertTrue(reportItemRepo.items.stream().noneMatch(i -> dbId.equals(i.getReportId())));
        AuditLog updateAudit2 = auditRepo.logs.stream()
                .filter(l -> "REPORT_UPDATE".equals(l.getAction()))
                .reduce((first, second) -> second).orElseThrow();
        assertEquals(reportId, updateAudit2.getObjectId());
    }

    @Test
    @DisplayName("delete 用数字 id 与 reportId 均成功并软删除，删除后两种 key 均 610002；不存在/非法 key 均 610002")
    void deleteByBothKeysAndInvalidKeys() {
        InspectionReport first = reportAppService.create(
                reportCommand("PASS", List.of(item("0x01", "子项"))), "creator");
        String firstReportId = first.getReportId();
        String firstDbId = String.valueOf(first.getId());

        reportAppService.delete(firstDbId, "deleter");
        assertTrue(reportRepo.reports.stream().filter(r -> firstReportId.equals(r.getReportId()))
                .allMatch(r -> Boolean.TRUE.equals(r.getDeleted())));
        assertNotFound("deleted numeric detail", assertThrows(RsmsException.class,
                () -> reportAppService.detail(firstDbId)));
        assertNotFound("deleted business detail", assertThrows(RsmsException.class,
                () -> reportAppService.detail(firstReportId)));
        AuditLog deleteAudit = auditRepo.logs.stream()
                .filter(l -> "REPORT_DELETE".equals(l.getAction()))
                .reduce((a, b) -> b).orElseThrow();
        assertEquals(firstReportId, deleteAudit.getObjectId());
        assertEquals("REPORT", deleteAudit.getObjectType());

        InspectionReport second = reportAppService.create(
                reportCommand("PASS", List.of(item("0x02", "子项2"))), "creator");
        String secondReportId = second.getReportId();
        String secondDbId = String.valueOf(second.getId());
        reportAppService.delete(secondReportId, "deleter2");
        assertNotFound("deleted business detail 2", assertThrows(RsmsException.class,
                () -> reportAppService.detail(secondReportId)));
        assertNotFound("deleted numeric detail 2", assertThrows(RsmsException.class,
                () -> reportAppService.detail(secondDbId)));
        AuditLog deleteAudit2 = auditRepo.logs.stream()
                .filter(l -> "REPORT_DELETE".equals(l.getAction()))
                .reduce((a, b) -> b).orElseThrow();
        assertEquals(secondReportId, deleteAudit2.getObjectId());
        assertTrue(auditRepo.logs.stream().noneMatch(l -> "REPORT_DELETE".equals(l.getAction())
                && (firstDbId.equals(l.getObjectId()) || secondDbId.equals(l.getObjectId()))));

        List<String> invalidKeys = java.util.Arrays.asList(
                "999999", "RPT_NONE", "", "   ", "99999999999999999999999999999999999999", null);
        for (String key : invalidKeys) {
            String label = String.valueOf(key);
            assertNotFound("detail " + label, assertThrows(RsmsException.class,
                    () -> reportAppService.detail(key)));
            assertNotFound("delete " + label, assertThrows(RsmsException.class,
                    () -> reportAppService.delete(key, "deleter")));
            assertNotFound("update " + label, assertThrows(RsmsException.class,
                    () -> reportAppService.update(key, reportCommand("PASS", null), "editor")));
        }
    }
}
