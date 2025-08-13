package com.brunomad.rb25.gateway;

import java.io.Closeable;
import java.nio.ByteBuffer;

public interface GatewayClient extends Closeable {
    // Tenta processar o pagamento. Retorna true se sucesso.
    boolean process(ByteBuffer payload) throws Exception;


    // Health check simples do gateway
    boolean isHealthy();

    // Retorna latência média simulada (ms)
    long getLatency();
    
    GatewayType getType();
    
	@Override
	public void close();
    
}