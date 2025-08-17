package com.brunomad.rb25;


import com.brunomad.rb25.gateway.GatewayClientFactory;
import com.brunomad.rb25.gateway.GatewayType;
import com.brunomad.rb25.payment.DisruptorPaymentProcessor;
import com.brunomad.rb25.payment.PaymentProcessor;
import com.brunomad.rb25.server.FirenioServer;
import com.brunomad.rb25.summary.DefaultRemoteClient;
import com.brunomad.rb25.summary.PaymentMetrics;
import com.brunomad.rb25.summary.RemoteClient;
import com.brunomad.rb25.summary.SummaryService;
import com.brunomad.rb25.utils.Configs;




/**
 * The application main class.
 */
public class Main {
	public static final int PORT = 8080;

	
    private Main() {
    }


    /**
     * Application main entry point.
     * @param args command line arguments.
     * @throws Exception 
     */
    public static void main(String[] args) throws Exception {
    	v1();
    }
    
    
    private static void v1() throws Exception {
    	final Configs configs = Configs.get();
		System.out.print(configs);

        final String node =  Configs.get().getNode();     
   		
		RemoteClient remoteClient = new DefaultRemoteClient(node, PORT);
		System.out.println("Gateway Default: " + Configs.get().getGatewayUrl(GatewayType.DEFAULT));
		System.out.println("Gateway Fallback: " + Configs.get().getGatewayUrl(GatewayType.FALLBACK));

		
		System.out.print("Initializing payment metrics....");
		final PaymentMetrics metrics = new PaymentMetrics();
		System.out.print("Initializing payment clientFactory....");
		final GatewayClientFactory clientFactory = new GatewayClientFactory();
		System.out.print("Initializing payment processor....");
		final PaymentProcessor paymentProcessor =	new DisruptorPaymentProcessor(metrics, clientFactory, configs); 
		System.out.print("Initializing payment SummaryService....");
        final SummaryService summaryService = new SummaryService(paymentProcessor.getMetrics(), remoteClient);
		System.out.print("Starting server...");
        final FirenioServer server = new FirenioServer(PORT, paymentProcessor, summaryService);
				
        System.out.println("Server is up!");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.close()));
        
    }



}
