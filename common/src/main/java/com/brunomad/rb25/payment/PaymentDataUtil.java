package com.brunomad.rb25.payment;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeFormatter;

public class PaymentDataUtil {
    private static final int METADATA_SIZE = Long.BYTES + Integer.BYTES; // 8 + 4 = 12 bytes
    private static final byte[] AMOUNT_FIELD = "\"amount\":".getBytes(StandardCharsets.UTF_8);
    private static final byte[] REQUESTED_AT_FIELD_PREFIX = ",\"requestedAt\":\"".getBytes(StandardCharsets.UTF_8);
    private static final byte[] CLOSE_BRACE = "\"}".getBytes(StandardCharsets.UTF_8);

    public static ByteBuffer create(ByteBuffer originalJsonBuffer, Instant requestedAt) {
        // Extrai valor em centavos direto do originalJsonBuffer
        int valueInCents = parseAmountInCents(originalJsonBuffer);

        // Formata requestedAt ISO8601
        String requestedAtStr = DateTimeFormatter.ISO_INSTANT.format(requestedAt);
        byte[] requestedAtBytes = requestedAtStr.getBytes(StandardCharsets.UTF_8);

        // Encontra posição do último '}'
        int lastBracePos = findLastBrace(originalJsonBuffer);
        if (lastBracePos < 0) throw new IllegalArgumentException("JSON inválido: não encontrou '}'");

        // Novo tamanho: metadados + JSON original até antes do último '}' + campo requestedAt + fechamento }
        int newSize = METADATA_SIZE
                + lastBracePos    // até antes do '}'
                + REQUESTED_AT_FIELD_PREFIX.length
                + requestedAtBytes.length
                + CLOSE_BRACE.length;

        ByteBuffer newBuffer = ByteBuffer.allocate(newSize);

        // 1) escreve metadados
        newBuffer.putLong(requestedAt.toEpochMilli());
        newBuffer.putInt(valueInCents);

        // 2) escreve JSON original até antes do último '}'
        // posição original pode estar com position!=0, criar slice para não alterar
        ByteBuffer slice = originalJsonBuffer.asReadOnlyBuffer();
        slice.position(0);
        slice.limit(lastBracePos);
        newBuffer.put(slice);

        // 3) escreve campo requestedAt
        newBuffer.put(REQUESTED_AT_FIELD_PREFIX);
        newBuffer.put(requestedAtBytes);
        newBuffer.put(CLOSE_BRACE);

        newBuffer.flip();

        return newBuffer;
    }

    public static long getRequestedAtMillis(ByteBuffer buffer) {
        return buffer.getLong(0);
    }

    public static int getValueInCents(ByteBuffer buffer) {
        return buffer.getInt(Long.BYTES);
    }

    public static ByteBuffer getJsonBuffer(ByteBuffer buffer) {
        ByteBuffer slice = buffer.asReadOnlyBuffer();
        slice.position(METADATA_SIZE);
        return slice.slice();
    }

    private static int parseAmountInCents(ByteBuffer buffer) {
        int idx = indexOf(buffer, AMOUNT_FIELD);
        if (idx == -1) throw new IllegalArgumentException("Campo 'amount' não encontrado");

        int pos = idx + AMOUNT_FIELD.length;

        // pula espaços e caracteres não numéricos
        while (pos < buffer.limit()) {
            byte b = buffer.get(pos);
            if ((b >= '0' && b <= '9') || b == '.') break;
            pos++;
        }

        long integerPart = 0;
        int fractionPart = 0;
        int fractionDigits = 0;
        boolean dotFound = false;

        for (; pos < buffer.limit(); pos++) {
            byte b = buffer.get(pos);
            if (b >= '0' && b <= '9') {
                if (!dotFound) integerPart = integerPart * 10 + (b - '0');
                else if (fractionDigits < 2) {
                    fractionPart = fractionPart * 10 + (b - '0');
                    fractionDigits++;
                }
            } else if (b == '.') {
                if (dotFound) break;
                dotFound = true;
            } else {
                break;
            }
        }

        while (fractionDigits < 2) {
            fractionPart *= 10;
            fractionDigits++;
        }

        return (int) (integerPart * 100 + fractionPart);
    }

    private static int findLastBrace(ByteBuffer buffer) {
        for (int i = buffer.limit() - 1; i >= buffer.position(); i--) {
            if (buffer.get(i) == (byte) '}') return i;
        }
        return -1;
    }

    private static int indexOf(ByteBuffer buffer, byte[] pattern) {
        outer:
        for (int i = buffer.position(); i <= buffer.limit() - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (buffer.get(i + j) != pattern[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    // Teste rápido
    public static void main(String[] args) {
        String json = "{\"correlationId\":\"abc-123\",\"amount\":19.90}";
        ByteBuffer bb = ByteBuffer.wrap(json.getBytes(StandardCharsets.UTF_8));

        Instant now = Instant.now();
        ByteBuffer buf = PaymentDataUtil.create(bb, now);

        System.out.println("requestedAtMillis: " + PaymentDataUtil.getRequestedAtMillis(buf));
        System.out.println("valueInCents: " + PaymentDataUtil.getValueInCents(buf));

        ByteBuffer jsonBuffer = PaymentDataUtil.getJsonBuffer(buf);
        byte[] arr = new byte[jsonBuffer.remaining()];
        jsonBuffer.get(arr);
        System.out.println("JSON final: " + new String(arr, StandardCharsets.UTF_8));
    }
}

