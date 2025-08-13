package com.brunomad.rb25.gateway;

import java.io.Closeable;

public class GatewayClientProvider implements Closeable {
    private final GatewayClient primary;
    private final GatewayClient fallback;

    public GatewayClientProvider(GatewayClient primary, GatewayClient fallback) {
        this.primary = primary;
        this.fallback = fallback;
    }
    
    public GatewayClient get(GatewayType type) {
        return switch (type) {
			case DEFAULT -> primary;
			case FALLBACK -> fallback;
		};
    }
    
    public GatewayClient getPrimary() {
        return primary;
    }

    public GatewayClient getFallback() {
        return fallback;
    }

	public void close() {
		this.primary.close();
		this.fallback.close();
	}
}