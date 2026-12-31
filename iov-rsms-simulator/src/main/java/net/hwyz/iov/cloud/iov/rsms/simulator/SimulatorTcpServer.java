package net.hwyz.iov.cloud.iov.rsms.simulator;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 模拟服务端平台 TCP 监听（Netty）；默认仅绑定本地非生产端口，独立于生产 IOV-RSMS。 */
@Component
public class SimulatorTcpServer {

    private static final Logger log = LoggerFactory.getLogger(SimulatorTcpServer.class);

    private final SimulatorProperties properties;
    private final SimulatorFrameProcessor processor;
    private final SimulatorStore store;
    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel serverChannel;

    public SimulatorTcpServer(SimulatorProperties properties, SimulatorFrameProcessor processor,
                              SimulatorStore store) {
        this.properties = properties;
        this.processor = processor;
        this.store = store;
    }

    @PostConstruct
    public void startIfEnabled() {
        if (properties.isTcpEnabled()) {
            start();
        }
    }

    public synchronized void start() {
        if (serverChannel != null) return;
        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup();
        try {
            ServerBootstrap bootstrap = new ServerBootstrap();
            bootstrap.group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .option(ChannelOption.SO_BACKLOG, 128)
                    .childOption(ChannelOption.SO_KEEPALIVE, true)
                    .childOption(ChannelOption.TCP_NODELAY, true)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ch.pipeline().addLast(new SimulatorNettyHandler(processor, store));
                        }
                    });
            serverChannel = bootstrap.bind(properties.getHost(), properties.getPort()).sync().channel();
            log.info("RSMS 模拟服务端平台已监听 {}:{}", properties.getHost(), actualPort());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模拟平台 TCP 监听启动失败", e);
        }
    }

    public int actualPort() {
        if (serverChannel == null) return properties.getPort();
        return ((java.net.InetSocketAddress) serverChannel.localAddress()).getPort();
    }

    @PreDestroy
    public synchronized void stop() {
        if (serverChannel != null) {
            serverChannel.close().syncUninterruptibly();
            serverChannel = null;
        }
        if (bossGroup != null) bossGroup.shutdownGracefully();
        if (workerGroup != null) workerGroup.shutdownGracefully();
        bossGroup = null;
        workerGroup = null;
    }
}
