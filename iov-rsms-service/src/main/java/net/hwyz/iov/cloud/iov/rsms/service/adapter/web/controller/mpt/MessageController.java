package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RequestParseSupport;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.MessageAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.MessageQuery;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 国标消息历史 API（/api/mpt/rsms/v1/messages）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/messages")
public class MessageController {

    private final MessageAppService messageAppService;

    @RequiresPermissions("iov:rsms:message:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "protocolVersion", required = false) String protocolVersion,
            @RequestParam(value = "samplingTimeStart", required = false) String samplingTimeStart,
            @RequestParam(value = "samplingTimeEnd", required = false) String samplingTimeEnd,
            @RequestParam(value = "targetId", required = false) String targetId,
            @RequestParam(value = "deliveryStatus", required = false) String deliveryStatus,
            @RequestParam(value = "errorCode", required = false) String errorCode,
            @RequestParam(value = "keyword", required = false) String keyword) {
        MessageQuery query = buildQuery(pageNum, pageSize, vin, messageType, protocolVersion,
                samplingTimeStart, samplingTimeEnd, targetId, deliveryStatus, errorCode, keyword);
        return ApiResponse.ok(RsmsWebSupport.pageView(messageAppService.list(query), pageNum, pageSize,
                RsmsWebAssembler::messageSummaryView));
    }

    @RequiresPermissions("iov:rsms:message:export")
    @GetMapping("/export")
    public ApiResponse<List<Map<String, Object>>> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "protocolVersion", required = false) String protocolVersion,
            @RequestParam(value = "samplingTimeStart", required = false) String samplingTimeStart,
            @RequestParam(value = "samplingTimeEnd", required = false) String samplingTimeEnd,
            @RequestParam(value = "targetId", required = false) String targetId,
            @RequestParam(value = "deliveryStatus", required = false) String deliveryStatus,
            @RequestParam(value = "errorCode", required = false) String errorCode,
            @RequestParam(value = "keyword", required = false) String keyword) {
        MessageQuery query = buildQuery(null, null, vin, messageType, protocolVersion,
                samplingTimeStart, samplingTimeEnd, targetId, deliveryStatus, errorCode, keyword);
        List<GbMessage> records = messageAppService.export(query, OperatorResolver.currentOperator());
        return ApiResponse.ok(records.stream().map(RsmsWebAssembler::messageSummaryView).toList());
    }

    @RequiresPermissions("iov:rsms:message:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(RsmsWebAssembler.messageDetailView(messageAppService.detail(id)));
    }

    private MessageQuery buildQuery(Integer pageNum, Integer pageSize, String vin, String messageType,
                                    String protocolVersion, String samplingTimeStart, String samplingTimeEnd,
                                    String targetId, String deliveryStatus, String errorCode, String keyword) {
        MessageQuery query = new MessageQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setVin(vin);
        query.setMessageType(messageType);
        query.setProtocolVersion(protocolVersion);
        query.setSamplingTimeStart(RequestParseSupport.parseInstant(samplingTimeStart, "samplingTimeStart"));
        query.setSamplingTimeEnd(RequestParseSupport.parseInstant(samplingTimeEnd, "samplingTimeEnd"));
        query.setTargetId(targetId);
        query.setDeliveryStatus(deliveryStatus);
        query.setErrorCode(errorCode);
        query.setKeyword(keyword);
        return query;
    }
}
