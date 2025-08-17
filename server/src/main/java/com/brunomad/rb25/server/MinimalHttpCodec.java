package com.brunomad.rb25.server;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.brunomad.rb25.payment.PaymentProcessor;
import com.brunomad.rb25.summary.SummaryService;
import com.brunomad.rb25.utils.Utils;
import com.firenio.buffer.ByteBuf;
import com.firenio.component.Channel;
import com.firenio.component.Frame;
import com.firenio.component.ProtocolCodec;

public class MinimalHttpCodec extends ProtocolCodec {
    private static final byte[] LINE_END = "\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] KEEP_ALIVE = "Connection: keep-alive\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CONTENT_LENGTH = "Content-Length: ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] CONTENT_TYPE = "Content-Type: application/json\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HTTP_OK = "HTTP/1.1 200 OK\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HTTP_NO_CONTENT = "HTTP/1.1 204 No Content\r\nConnection: keep-alive\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HTTP_BAD_REQUEST = "HTTP/1.1 400 Bad Request\r\nConnection: keep-alive\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HTTP_NOT_FOUND = "HTTP/1.1 404 Not Found\r\nConnection: keep-alive\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] REQ_POST_PAYMENTS = "POST /payments".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] REQ_GET_PAYMENTS_SUMMARY = "GET /payments-summary".getBytes(StandardCharsets.US_ASCII);

    
    private final PaymentProcessor paymentProcessor;
    private final SummaryService summaryService;
    

    public MinimalHttpCodec(PaymentProcessor paymentProcessor, SummaryService summaryService) {
        this.paymentProcessor = paymentProcessor;
        this.summaryService = summaryService;
    }

    @Override
    public Frame decode(Channel ch, ByteBuf src) {
        int readable = src.readableBytes();
        if (readable == 0) return null;

        ByteBuffer nioBuffer = src.nioReadBuffer();

        // Verifica qual rota
        if (isPostPayment(nioBuffer)) {
            handlePostPayments(ch, nioBuffer);
        } else if (isGetSummary(nioBuffer)) {
            handleGetSummary(ch, nioBuffer);
        } else {
            sendNotFound(ch);
        }
        

        // Remove o request atual do buffer, mas mantém conexão viva
        src.clear();

        return null;
    }
    
    private boolean isPostPayment(ByteBuffer buffer) {
    	return startsWith(buffer, REQ_POST_PAYMENTS);
    }
    
    private boolean isGetSummary(ByteBuffer buffer) {
    	return startsWith(buffer, REQ_GET_PAYMENTS_SUMMARY);
    }

    private boolean startsWith(ByteBuffer buffer, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (buffer.get(i) != prefix[i]) return false;
        }
        return true;
    }

    private void handlePostPayments(Channel ch, ByteBuffer nioBuffer) {
        int headerEnd = findHeaderEnd(nioBuffer);
        if (headerEnd == -1) {
            sendBadRequest(ch);
            return;
        }

        int contentLength = extractContentLength(nioBuffer, headerEnd);
        if (contentLength < 0) {
            sendBadRequest(ch);
            return;
        }

        nioBuffer.position(headerEnd);
        ByteBuffer bodySlice = nioBuffer.slice();
        bodySlice.limit(contentLength);

        paymentProcessor.submit(bodySlice);

        sendNoContent(ch);
    }


    private void handleGetSummary(Channel ch, ByteBuffer nioBuffer) {
        Instant from = null;
        Instant to = null;
        boolean internal = false;

        // Extrai querystring se houver
        int limit = nioBuffer.limit();
        int qIndex = -1;
        for (int i = 0; i < limit; i++) {
            if (nioBuffer.get(i) == '?') {
                qIndex = i + 1;
                break;
            }
        }

        if (qIndex != -1) {
            int pos = qIndex;
            while (pos < limit) {
                int eqIndex = -1;
                int ampIndex = -1;
                for (int i = pos; i < limit; i++) {
                    byte b = nioBuffer.get(i);
                    if (b == '=') eqIndex = i;
                    else if (b == '&' || b == ' ') {
                        ampIndex = i;
                        break;
                    }
                }
                if (eqIndex == -1) break;

                String key = asciiSubstring(nioBuffer, pos, eqIndex);
                String value;
                if (ampIndex == -1) {
                    value = asciiSubstring(nioBuffer, eqIndex + 1, limit);
                    pos = limit;
                } else {
                    value = asciiSubstring(nioBuffer, eqIndex + 1, ampIndex);
                    pos = ampIndex + 1;
                }

                try {
                    if ("from".equals(key)) from = Instant.parse(value);
                    else if ("to".equals(key)) to = Instant.parse(value);
                    else if ("internal".equals(key)) internal = Boolean.parseBoolean(value);
                } catch (Exception ignored) { }
            }
        }

        if (from == null) from = Instant.now().minus(1, ChronoUnit.DAYS);
        if (to == null) to = Instant.now().plus(1, ChronoUnit.DAYS);

        byte[] summaryJson = summaryService.getSummaryAsJsonBytes(from, to, internal);
        
        sendOkWithJson(ch, summaryJson);
    }

    private String asciiSubstring(ByteBuffer buffer, int start, int end) {
        byte[] tmp = new byte[end - start];
        for (int i = start; i < end; i++) {
            tmp[i - start] = buffer.get(i);
        }
        return new String(tmp, StandardCharsets.US_ASCII);
    }

    private int findHeaderEnd(ByteBuffer buf) {
        for (int i = 0; i < buf.limit() - 3; i++) {
            if (buf.get(i) == '\r' && buf.get(i + 1) == '\n'
                    && buf.get(i + 2) == '\r' && buf.get(i + 3) == '\n') {
                return i + 4;
            }
        }
        return -1;
    }

    private int extractContentLength(ByteBuffer buf, int headerEnd) {
        String headers = asciiSubstring(buf, 0, headerEnd);
        int idx = headers.toLowerCase().indexOf("content-length:");
        if (idx == -1) return -1;
        int endLine = headers.indexOf("\r\n", idx);
        if (endLine == -1) return -1;
        try {
            return Integer.parseInt(headers.substring(idx + 15, endLine).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
    
    private void sendOkWithJson(Channel ch, byte[] payload) {
        byte[] lengthValue = Utils.convertIntToAscii(payload.length);
        int headersLength = HTTP_OK.length + CONTENT_TYPE.length + CONTENT_LENGTH.length + lengthValue.length + LINE_END.length + KEEP_ALIVE.length;	

        ByteBuf buf = ch.alloc().allocate(headersLength + payload.length);
        buf.writeBytes(HTTP_OK);
        buf.writeBytes(CONTENT_TYPE);
        buf.writeBytes(CONTENT_LENGTH);
        buf.writeBytes(lengthValue);
        buf.writeBytes(LINE_END);
        buf.writeBytes(KEEP_ALIVE);
        buf.writeBytes(payload);
        ch.writeAndFlush(buf);    	
    }

    private void sendNoContent(Channel ch) {
        ByteBuf buf = ch.alloc().allocate(HTTP_NO_CONTENT.length);
        buf.writeBytes(HTTP_NO_CONTENT);
        ch.writeAndFlush(buf);
    }
    
    private void sendBadRequest(Channel ch) {
        ByteBuf buf = ch.alloc().allocate(HTTP_BAD_REQUEST.length);
        buf.writeBytes(HTTP_BAD_REQUEST);
        ch.writeAndFlush(buf);
    }

    private void sendNotFound(Channel ch) {
        ByteBuf buf = ch.alloc().allocate(HTTP_NOT_FOUND.length);
        buf.writeBytes(HTTP_NOT_FOUND);
        ch.writeAndFlush(buf);
    }

    @Override
    public String getProtocolId() {
        return "minimal-http-keepalive";
    }

    @Override
    public int getHeaderLength() {
        return 0;
    }
}
