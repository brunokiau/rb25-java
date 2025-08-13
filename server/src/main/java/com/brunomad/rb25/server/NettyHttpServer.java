package com.brunomad.rb25.server;

import java.io.Closeable;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import com.brunomad.rb25.payment.PaymentProcessor;
import com.brunomad.rb25.summary.SummaryService;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.MultiThreadIoEventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioIoHandler;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpHeaderNames;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.codec.http.QueryStringDecoder;

public class NettyHttpServer implements Closeable {

    private final int port;
    private final PaymentProcessor paymentProcessor;
    private final SummaryService summaryService;

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;

    public NettyHttpServer(int port, PaymentProcessor paymentProcessor, SummaryService summaryService) throws InterruptedException {
        this.port = port;
        this.paymentProcessor = paymentProcessor;
        this.summaryService = summaryService;
        
        this.start();
    }

    public void start() throws InterruptedException {
        bossGroup = new MultiThreadIoEventLoopGroup(1, NioIoHandler.newFactory());
        workerGroup = new MultiThreadIoEventLoopGroup(Executors.newVirtualThreadPerTaskExecutor(), NioIoHandler.newFactory());

        try {
            ServerBootstrap b = new ServerBootstrap();
            b.group(bossGroup, workerGroup)
             .channel(NioServerSocketChannel.class)
             .childHandler(new ChannelInitializer<SocketChannel>() {
                 @Override
                 protected void initChannel(SocketChannel ch) {
                     ChannelPipeline p = ch.pipeline();
                     p.addLast(new HttpServerCodec());
                     p.addLast(new HttpObjectAggregator(8192)); // agrega FullHttpRequest até 8KB
                     p.addLast(new HttpServerHandler());
                 }
             });

            Channel ch = b.bind(port).sync().channel();
            System.out.println("Netty HTTP Server started on port " + port);
            ch.closeFuture().sync();
        } finally {
            shutdown();
        }
    }

    public void shutdown() {
        if (bossGroup != null) bossGroup.shutdownGracefully();
        if (workerGroup != null) workerGroup.shutdownGracefully();
        paymentProcessor.close();
    }

    private class HttpServerHandler extends SimpleChannelInboundHandler<FullHttpRequest> {

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
            try {
                if (HttpMethod.POST.equals(req.method()) && "/payments".equals(req.uri())) {
                    handlePostPayments(ctx, req);
                } else if (HttpMethod.GET.equals(req.method()) && req.uri().startsWith("/payments/summary")) {
                    handleGetSummary(ctx, req);
                } else {
                    sendNotFound(ctx);
                }
            } catch (Exception e) {
                e.printStackTrace();
                sendInternalServerError(ctx);
            }
        }

        private void handlePostPayments(ChannelHandlerContext ctx, FullHttpRequest req) {
            ByteBuf content = req.content();
            ByteBuffer nioBuffer = content.nioBuffer();

            // Cria slice para garantir posição 0 e limite correto, evitando alteração do buffer original
            ByteBuffer slice = nioBuffer.slice();

            paymentProcessor.submit(slice);

            sendNoContent(ctx);
        }

        private void handleGetSummary(ChannelHandlerContext ctx, FullHttpRequest req) {
            QueryStringDecoder decoder = new QueryStringDecoder(req.uri());
            Map<String, List<String>> params = decoder.parameters();

            Instant from = parseInstant(params.get("from"), Instant.now().minus(1, ChronoUnit.DAYS));
            Instant to = parseInstant(params.get("to"), Instant.now().plus(1, ChronoUnit.DAYS));
            boolean internal = parseBoolean(params.get("internal"), false);

            byte[] summaryJson = summaryService.getSummaryAsJsonBytes(from, to, internal);

            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.OK,
                    Unpooled.wrappedBuffer(summaryJson)
            );
            response.headers()
                    .set(HttpHeaderNames.CONTENT_TYPE, "application/json")
                    .setInt(HttpHeaderNames.CONTENT_LENGTH, summaryJson.length);

            ctx.writeAndFlush(response);
        }

        private Instant parseInstant(List<String> values, Instant defaultValue) {
            if (values == null || values.isEmpty()) {
                return defaultValue;
            }
            try {
                return Instant.parse(values.get(0));
            } catch (Exception e) {
                return defaultValue;
            }
        }

        private boolean parseBoolean(List<String> values, boolean defaultValue) {
            if (values == null || values.isEmpty()) {
                return defaultValue;
            }
            return Boolean.parseBoolean(values.get(0));
        }

        private void sendNoContent(ChannelHandlerContext ctx) {
            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.NO_CONTENT
            );
            ctx.writeAndFlush(response);
        }

        private void sendNotFound(ChannelHandlerContext ctx) {
            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.NOT_FOUND,
                    Unpooled.copiedBuffer("Not Found", StandardCharsets.UTF_8)
            );
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=UTF-8");
            ctx.writeAndFlush(response);
        }

        private void sendInternalServerError(ChannelHandlerContext ctx) {
            FullHttpResponse response = new DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.INTERNAL_SERVER_ERROR,
                    Unpooled.copiedBuffer("Internal Server Error", StandardCharsets.UTF_8)
            );
            response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=UTF-8");
            ctx.writeAndFlush(response);
        }
    }

	@Override
	public void close() {
		this.shutdown();		
	}
}
