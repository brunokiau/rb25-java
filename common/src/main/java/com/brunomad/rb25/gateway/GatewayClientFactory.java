package com.brunomad.rb25.gateway;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.List;

import com.brunomad.rb25.utils.Configs;

public class GatewayClientFactory implements Closeable {
	private List<GatewayClient> clients = new ArrayList<>();
	
	public synchronized GatewayClient newGatewayClient(Configs configs, GatewayType type) {
		try {

			NettyGatewayClient client = new NettyGatewayClient(configs.getGatewayHost(type), 
					configs.getGatewayPort(type), type, 
					configs.getGatewayTimeout());
			clients.add(client);
			System.out.println("Created a new gateway client instance. type=" + type + "  host=" + configs.getGatewayUrl(type) + " total=" + clients.size());
			return client;
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
	
	public GatewayClientProvider newGatewayProvider(Configs configs)  {
		return new GatewayClientProvider(newGatewayClient(configs, GatewayType.DEFAULT), 
				newGatewayClient(configs, GatewayType.FALLBACK));
		
	}

	@Override
	public void close() {
		for (GatewayClient client : clients) {
			client.close();
		}
	}

}
