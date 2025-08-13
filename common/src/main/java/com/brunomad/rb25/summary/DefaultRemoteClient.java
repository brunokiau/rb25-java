package com.brunomad.rb25.summary;


import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.stream.Collectors;

public class DefaultRemoteClient implements RemoteClient {

    private final String host;
    private final int port;
    private final HttpClient httpClient;
    private final String url;

    public DefaultRemoteClient(String host, int port) {
        this.host = host;
        this.port = port;
        this.httpClient = HttpClient.newHttpClient();
        this.url = String.format("http://%s:%s/payments-summary", this.host, this.port);
    }

    @Override
    public String sendGet(Map<String, String> params) throws Exception {
        // Monta query string
        String query = params.entrySet().stream()
                .map(e -> e.getKey()+ "=" + e.getValue())
                .collect(Collectors.joining("&", "?", ""));

        // Cria requisição GET
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url + (query.length() > 1 ? query : "")))
                .header("Content-Type", "application/json")
                .GET()
                .build();

        // Envia e retorna resposta como String
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        return response.body();
    }

	@Override
	public void close() {
		this.httpClient.close();
	}
	
	public static void main(String[] args) {
		Map<String, String> params = Map.of();
        String query = params.entrySet().stream()
                .map(e -> e.getKey()+ "=" + e.getValue())
                .collect(Collectors.joining("&", "?", ""));
		System.out.println(query);
	}
}
