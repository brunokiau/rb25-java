package com.brunomad.rb25.utils;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;

public final class Utils {

    public static String extractString(String json, String prefix, String suffix) {
        int start = json.indexOf(prefix);
        if (start < 0) {
        	return null;
        }
        start += prefix.length();
        int end = json.indexOf(suffix, start);
        if (end < 0) throw new IllegalArgumentException("Unclosed field: " + prefix);
        return json.substring(start, end);
    }
    
    public static String readStream(InputStream is) throws IOException {
        byte[] buffer = is.readAllBytes();
        String string = new String(buffer, StandardCharsets.UTF_8);
        return string;
    }
    
    
    public static long parseAmountInCents(String amountStr) {
        BigDecimal amount = new BigDecimal(amountStr)
                                .setScale(2, RoundingMode.HALF_UP)
                                .movePointRight(2);
        return amount.longValueExact(); 
    }

    
    public static byte[] convertIntToAscii(int value) {
        if (value == 0) {
            return new byte[] {'0'};
        }
        
        boolean negative = value < 0;
        int v = negative ? -value : value;
        
        int length = (int) Math.log10(v) + 1 + (negative ? 1 : 0);
        byte[] buf = new byte[length];
        
        int pos = length - 1;
        while (v > 0) {
            buf[pos--] = (byte) ('0' + (v % 10));
            v /= 10;
        }
        if (negative) {
            buf[0] = (byte) '-';
        }
        
        return buf;
    }

    
    public static int readLine(PushbackInputStream in, byte[] buffer) throws IOException {
        int pos = 0;
        int b;

        while ((b = in.read()) != -1) {
            if (b == '\n') {
                // Trata \r\n ou \n isolado
                if (pos > 0 && buffer[pos - 1] == '\r') {
                    pos--; // remove o \r
                }
                return pos;
            } else if (b == '\r') {
                int next = in.read();
                if (next != '\n' && next != -1) {
                    in.unread(next); // só \r isolado
                }
                return pos;
            }

            if (pos >= buffer.length) throw new IOException("Line too long");

            buffer[pos++] = (byte) b;
        }

        return pos == 0 ? -1 : pos;
    }

    public static boolean startsWithIgnoreCase(byte[] buf, int offset, int len, byte[] prefix) {
        int plen = prefix.length;
        if (len < plen) return false;

        for (int i = 0; i < plen; i++) {
            byte a = buf[offset + i];
            byte b = prefix[i];

            if (a == b) continue;

            // Normaliza para minúsculo, se for letra ASCII
            if ('A' <= a && a <= 'Z') a += 32;
            if ('A' <= b && b <= 'Z') b += 32;

            if (a != b) return false;
        }
        return true;
    }

}
