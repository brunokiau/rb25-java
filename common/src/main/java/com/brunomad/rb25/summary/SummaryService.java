package com.brunomad.rb25.summary;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import com.brunomad.rb25.gateway.GatewayType;
import com.brunomad.rb25.summary.PaymentMetrics.Result;
import com.brunomad.rb25.utils.Utils;


public class SummaryService implements Closeable {
	private final PaymentMetrics paymentMetrics;
	private final RemoteClient remoteClient;

	public SummaryService(PaymentMetrics paymentMetrics, RemoteClient remoteClient) {
		this.paymentMetrics = paymentMetrics;
	    this.remoteClient = remoteClient;
	}

	
	public String getSummaryAsJson(Instant from, Instant to, boolean internal) {
		return new String(getSummaryAsJsonBytes(from, to, internal), StandardCharsets.UTF_8);
	}
	
	public byte[] getSummaryAsJsonBytes(Instant from, Instant to, boolean internal) {
	    Map<String, Summary> summary = getSummary(from, to, internal);

	    Summary defaultSummary = summary.getOrDefault(GatewayType.DEFAULT.name().toLowerCase(), new Summary(0, 0));
	    Summary fallbackSummary = summary.getOrDefault(GatewayType.FALLBACK.name().toLowerCase(), new Summary(0, 0));

	    try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
	         OutputStreamWriter writer = new OutputStreamWriter(baos, StandardCharsets.US_ASCII)) {

	        writer.write("{\n");
	        writer.write("  \"default\": {\n");
	        writer.write("    \"totalRequests\": " + defaultSummary.getTotalRequests() + ",\n");
	        writer.write("    \"totalAmount\": " + defaultSummary.getTotalAmountFormatted() + "\n");
	        writer.write("  },\n");
	        writer.write("  \"fallback\": {\n");
	        writer.write("    \"totalRequests\": " + fallbackSummary.getTotalRequests() + ",\n");
	        writer.write("    \"totalAmount\": " + fallbackSummary.getTotalAmountFormatted() + "\n");
	        writer.write("  }\n");
	        writer.write("}");
	        writer.flush();

	        return baos.toByteArray();
	    } catch (IOException e) {
	    	System.err.println("Error generating JSON");
	    	e.printStackTrace();
	    }

	    return new byte[0];
	}
	
	
	public Map<String, Summary> getSummary(Instant from, Instant to, boolean internal) {
		Map<String, Summary> local = this.getLocalSummary(from, to);
		
	    if (internal) {
	    	return local;
	    }
	    
	    final Map<String, Summary> remote = getRemoteSummary(from, to);


	    return mergeSummaries(local, remote);
	}

    private Map<String, Summary> getLocalSummary(Instant from, Instant to) {
        Map<GatewayType, Result> rawMetrics = paymentMetrics.getMetricsInRange(from.toEpochMilli(), to.toEpochMilli());

        Map<String, Summary> summary = new HashMap<>();
        for (Map.Entry<GatewayType, Result> entry : rawMetrics.entrySet()) {
            Result r = entry.getValue();
            summary.put(entry.getKey().name().toLowerCase(), new Summary(r.getTotalRequests(), r.getTotalAmount()));
        }
        return summary;
    }

    
    private Map<String, Summary> getRemoteSummary(Instant from, Instant to) {
    	;

        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                String response = this.remoteClient.sendGet(Map.of("from", from.toString(),"to", to.toString(), "internal", "true"));
                return this.parseSummaryJson(response);
            } catch (Exception e) {
                if (attempt == 2) {
                    e.printStackTrace();
                } else {
                    try {
                        Thread.sleep(200 * (attempt + 1));
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }

        return Map.of();
    }


	public Map<String, Summary> parseSummaryJson(String json) {
	    Map<String, Summary> result = new HashMap<>();

	    int index = 0;
	    while ((index = json.indexOf('"', index)) != -1) {
	        int keyStart = index + 1;
	        int keyEnd = json.indexOf('"', keyStart);
	        if (keyEnd == -1) break;

	        String key = json.substring(keyStart, keyEnd);
	        index = keyEnd + 1;

	        int totalRequestsIndex = json.indexOf("\"totalRequests\"", index);
	        if (totalRequestsIndex == -1) break;

	        int colon1 = json.indexOf(':', totalRequestsIndex);
	        int comma1 = json.indexOf(',', colon1);
	        long totalRequests = Long.parseLong(json.substring(colon1 + 1, comma1).trim());

	        int totalAmountIndex = json.indexOf("\"totalAmount\"", comma1);
	        int colon2 = json.indexOf(':', totalAmountIndex);
	        int endBrace = json.indexOf('}', colon2);
	        long totalAmount = Utils.parseAmountInCents(json.substring(colon2 + 1, endBrace).trim());

	        result.put(key, new Summary(totalRequests, totalAmount));
	        index = endBrace + 1;
	    }

	    return result;
	}

	
	private Map<String, Summary> mergeSummaries(Map<String, Summary> local, Map<String, Summary> remote) {
	    Map<String, Summary> merged = new HashMap<>(local);

	    for (Map.Entry<String, Summary> entry : remote.entrySet()) {
	        String key = entry.getKey();
	        Summary remoteSummary = entry.getValue();

	        merged.merge(key, remoteSummary, (s1, s2) ->
	            new Summary(
	                s1.getTotalRequests() + s2.getTotalRequests(),
	                s1.getTotalAmount() + s2.getTotalAmount()
	            )
	        );
	    }

	    return merged;
	}


	@Override
	public void close() {
		this.remoteClient.close();
	}



}
