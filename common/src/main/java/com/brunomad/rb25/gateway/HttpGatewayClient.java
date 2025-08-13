package com.brunomad.rb25.gateway;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;

public class HttpGatewayClient implements GatewayClient {
	private final GatewayType type;
    private final HttpClient httpClient;
	private URI url;
    
    public HttpGatewayClient(String host, int port, GatewayType type, Duration requestTimeout) {
    	this.type = type;
        this.httpClient = HttpClient.newHttpClient();
        this.url = URI.create(String.format("http://%s:%s/payments", host, port));
    }

	

	@Override
	public boolean process(ByteBuffer payload) throws Exception {
		ByteBuffer duplicate = payload.asReadOnlyBuffer();
		byte[] content = new byte[duplicate.remaining()];
		duplicate.get(content);

		
        HttpRequest request = HttpRequest.newBuilder()
                .uri(url)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofByteArray(content))
                .build();

        // Envia e retorna resposta como String
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        return  status > 200 && status < 300;
	}

	@Override
	public boolean isHealthy() {
		return true;
	}

	@Override
	public long getLatency() {
		return 0;
	}

	@Override
	public GatewayType getType() {
		return this.type;
	}

	@Override
	public void close() {
		this.httpClient.close();
	}

}
