package com.brunomad.rb25.gateway;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpHeaderValues;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;

public class NettyGatewayClient implements GatewayClient {

    private final GatewayType type;
    private final String host;
    private final int port;
    private final String basePath;

    private final Duration requestTimeout;
    private final Bootstrap bootstrap;
    private final EventLoopGroup group;

    private volatile Channel channel;
    private final AtomicReference<CompletableFuture<Boolean>> pendingResponse = new AtomicReference<>();

    public NettyGatewayClient(String host, int port, GatewayType type, Duration requestTimeout) throws Exception {
        this.type = type;
        this.host = host;
        this.port = port;
        this.basePath = "/payments";
        this.requestTimeout = requestTimeout;

        this.group = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        this.bootstrap = new Bootstrap();

        bootstrap.group(group)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.TCP_NODELAY, true)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ChannelPipeline p = ch.pipeline();
                        p.addLast(new ReadTimeoutHandler((int) requestTimeout.getSeconds()));
                        p.addLast(new WriteTimeoutHandler((int) requestTimeout.getSeconds()));
                        p.addLast(new HttpClientCodec());
                        p.addLast(new HttpObjectAggregator(64 * 1024));
                        p.addLast(new ResponseHandler());
                    }
                });

        connect(); // conecta inicialmente
    }

    private synchronized void connect() throws InterruptedException {
        if (channel != null && channel.isActive()) {
            return;
        }
        if (channel != null) {
            channel.close().sync();
        }
        channel = bootstrap.connect(new InetSocketAddress(host, port)).sync().channel();
    }

    @Override
    public boolean process(ByteBuffer payload) throws Exception {
        if (payload == null) throw new IllegalArgumentException("payload == null");

        // garante canal ativo ou reconecta
        if (channel == null || !channel.isActive()) {
            connect();
        }

        // prepara buffer netty (não modifica original)
        ByteBuffer slice = payload.duplicate();
        int length = slice.remaining();
        
        // TODO debug ------------------------
//        ByteBuffer logBuf = slice.asReadOnlyBuffer();
//        byte[] bytes = new byte[logBuf.remaining()];
//        logBuf.get(bytes);
//        String body = new String(bytes, StandardCharsets.UTF_8);
//        System.out.println("Enviando request para " + basePath + " com payload: " + body);
        // ----------------------------------------
        
        ByteBuf nettyBuf = Unpooled.wrappedBuffer(slice).retain();

        FullHttpRequest request = new DefaultFullHttpRequest(
                HttpVersion.HTTP_1_1,
                io.netty.handler.codec.http.HttpMethod.POST,
                basePath,
                nettyBuf);

        request.headers().set(HttpHeaderNames.HOST, host);
        request.headers().set(HttpHeaderNames.CONTENT_TYPE, "application/json");
        request.headers().setInt(HttpHeaderNames.CONTENT_LENGTH, length);
        request.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE);

        CompletableFuture<Boolean> fut = new CompletableFuture<>();
        if (!pendingResponse.compareAndSet(null, fut)) {
            // ainda aguardando resposta anterior (client é single-thread por design)
            throw new IllegalStateException("Request already in flight");
        }

        channel.writeAndFlush(request).addListener((ChannelFutureListener) cf -> {
            if (!cf.isSuccess()) {
                CompletableFuture<Boolean> p = pendingResponse.getAndSet(null);
                if (p != null) p.completeExceptionally(cf.cause());
            }
            // sucesso no envio: aguarda resposta no handler
        });

        Boolean ok;
        try {
            ok = fut.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            CompletableFuture<Boolean> p = pendingResponse.getAndSet(null);
            if (p != null) p.completeExceptionally(ex);
            throw ex;
        }
        return ok != null && ok;
    }

    @Override
    public GatewayType getType() {
        return type;
    }

    @Override
    public void close() {
        try {
            if (channel != null) {
                channel.close().sync();
            }
            group.shutdownGracefully().sync();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }


    private class ResponseHandler extends SimpleChannelInboundHandler<FullHttpResponse> {
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpResponse msg) {
            CompletableFuture<Boolean> fut = pendingResponse.getAndSet(null);
            if (fut == null) {
                return; // resposta inesperada, ignorar
            }

            int status = msg.status().code();
            boolean ok = (status >= 200 && status < 300) || status == 422;

            // TODO debug ------------------------
//            if (!ok) {
//                String body = msg.content().toString(StandardCharsets.UTF_8);
//                System.out.println("Gateway response status: " + status + ", body: " + body);
//            }

            fut.complete(ok);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            CompletableFuture<Boolean> fut = pendingResponse.getAndSet(null);
            if (fut != null) {
                fut.completeExceptionally(cause);
            }
            ctx.close();
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) throws Exception {
            CompletableFuture<Boolean> fut = pendingResponse.getAndSet(null);
            if (fut != null && !fut.isDone()) {
                fut.completeExceptionally(new RuntimeException("Channel closed before response"));
            }
            super.channelInactive(ctx);
        }
    }


	@Override
	public boolean isHealthy() {
		return false;
	}

	@Override
	public long getLatency() {
		return 0;
	}
}
