package net.hwyz.iov.cloud.iov.rsms.simulator;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbTcpFrameDecoder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public class SimulatorNettyHandler extends SimpleChannelInboundHandler<ByteBuf> {

    private static final Logger log = LoggerFactory.getLogger(SimulatorNettyHandler.class);

    private final SimulatorFrameProcessor processor;
    private final SimulatorStore store;
    private final GbTcpFrameDecoder decoder = new GbTcpFrameDecoder();
    private SimSession session;

    public SimulatorNettyHandler(SimulatorFrameProcessor processor, SimulatorStore store) {
        this.processor = processor;
        this.store = store;
    }

    @Override
    public void channelActive(ChannelHandlerContext ctx) {
        String remote = remoteAddress(ctx);
        Instant now = Instant.now();
        session = SimSession.builder()
                .sessionId("SIM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase())
                .remoteAddress(remote)
                .connectedAt(now)
                .lastActivityAt(now)
                .loggedIn(false)
                .frameCount(0)
                .status("CONNECTED")
                .build();
        store.saveSession(session);
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) {
        byte[] chunk = new byte[msg.readableBytes()];
        msg.readBytes(chunk);
        List<byte[]> frames = decoder.feed(chunk);
        for (byte[] frame : frames) {
            FrameProcessResult result = processor.process(session, remoteAddress(ctx), frame, Instant.now());
            for (byte[] response : result.getResponses()) {
                if (result.getDelayMs() > 0) {
                    ctx.executor().schedule(() -> writeIfActive(ctx, response), result.getDelayMs(),
                            java.util.concurrent.TimeUnit.MILLISECONDS);
                } else {
                    writeIfActive(ctx, response);
                }
            }
            if (result.isCloseConnection()) {
                ctx.close();
                return;
            }
        }
    }

    private void writeIfActive(ChannelHandlerContext ctx, byte[] bytes) {
        if (ctx.channel().isActive()) {
            ctx.writeAndFlush(ctx.alloc().buffer(bytes.length).writeBytes(bytes));
        }
    }

    private String remoteAddress(ChannelHandlerContext ctx) {
        if (ctx.channel().remoteAddress() instanceof InetSocketAddress addr) {
            return addr.getAddress().getHostAddress() + ":" + addr.getPort();
        }
        return String.valueOf(ctx.channel().remoteAddress());
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        if (session != null) {
            session.setLastActivityAt(Instant.now());
            if (Boolean.TRUE.equals(session.getLoggedIn())) {
                session.setLoggedIn(false);
                session.setStatus("DISCONNECTED");
                store.updateSession(session);
            } else if (session.getStatus() == null || "CONNECTED".equals(session.getStatus())) {
                session.setStatus("DISCONNECTED");
                store.updateSession(session);
            }
        }
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.warn("模拟平台连接处理异常: {}", cause.getMessage());
        ctx.close();
    }
}
