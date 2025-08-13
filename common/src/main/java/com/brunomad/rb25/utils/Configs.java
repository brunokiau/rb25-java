package com.brunomad.rb25.utils;

import java.net.URI;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import com.brunomad.rb25.gateway.GatewayType;

public class Configs {
	private static final Configs CONFIGS = new Configs();
    private Map<String, String> config = System.getenv();

    
    public static Configs get() {
    	return CONFIGS;
    }
	
	
	public String getNode() {
        return config.getOrDefault("NODE", null);       
	}

	
	public String getGatewayUrl(GatewayType type) {
		return switch (type) {
			case DEFAULT ->  config.getOrDefault("PAYMENT_PROCESSOR_DEFAULT", "http://localhost:8001");
			case FALLBACK ->config.getOrDefault("PAYMENT_PROCESSOR_FALLBACK", "http://localhost:8002");
		};
	}

	public String getGatewayHost(GatewayType type) {
		return URI.create(getGatewayUrl(type)).getHost();
	}

	public int getGatewayPort(GatewayType type) {
		return URI.create(getGatewayUrl(type)).getPort();
	}
	
	public boolean isUseVirtualThreads() {
		return Boolean.parseBoolean(config.getOrDefault("USE_VIRTUAL_THREADS", "true"));
	}
	
	public int getThreadCount() {
		return Integer.parseInt(config.getOrDefault("THREAD_COUNT", "10"));
	}
	
	public int getMaxAttempts() {
		return Integer.parseInt(config.getOrDefault("MAX_ATTEMPS", "3"));
	}
	
	public long getBackoffMillis() {
		return Long.parseLong(config.getOrDefault("BACKOFF", "150"));
	}
	
	public boolean isFallbackEnabled() {
		return Boolean.parseBoolean(config.getOrDefault("FALLBACK", "true"));
	}
	
	public Duration getGatewayTimeout() {
		return Duration.of(Long.parseLong(config.getOrDefault("PAYMENT_PROCESSOR_TIMEOUT", "150")), ChronoUnit.MILLIS);
	}
	
	public int getMaxErrors() {
		return Integer.parseInt(config.getOrDefault("PAYMENT_PROCESSOR_MAX_ERRORS", "50"));
	}
	
	@Override
	public String toString() {
		StringBuilder s = new StringBuilder();
		
		s.append("defaultServer=[");
		s.append(getGatewayUrl(GatewayType.DEFAULT));
		
		s.append("] fallbackServer=[");
		s.append(getGatewayUrl(GatewayType.FALLBACK));

		s.append("] threadCount=[");
		s.append(getThreadCount());
		
		s.append("] useVirtualThreads=[");
		s.append(isUseVirtualThreads());
		
		s.append("] maxAttempts=[");
		s.append(getMaxAttempts());

		s.append("] backoffMillis=[");
		s.append(getBackoffMillis());

		s.append("] fallbackEnabled=");
		s.append(isFallbackEnabled());
		s.append("]\n");
		
		return s.toString();
	}

}
