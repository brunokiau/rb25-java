package com.brunomad.rb25.payment;

import java.io.Closeable;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.brunomad.rb25.gateway.GatewayClient;
import com.brunomad.rb25.gateway.GatewayClientFactory;
import com.brunomad.rb25.gateway.GatewayClientProvider;
import com.brunomad.rb25.gateway.GatewayType;
import com.brunomad.rb25.summary.PaymentMetrics;
import com.brunomad.rb25.utils.Configs;

public final class QueuePaymentProcessor implements Closeable, PaymentProcessor {
    private final PaymentMetrics metrics;
    private final GatewayClientFactory gatewayClientFactory;
    
    private final LinkedBlockingQueue<PaymentEvent> queue;
    private final ExecutorService executor;
    private final ThreadLocal<GatewayClientProvider> threadLocalClient;
    
    private final int maxErrors;
    private final int maxAttempts;
    private final long backoffMillis;
    private final boolean enableFallback;


    public QueuePaymentProcessor(PaymentMetrics metrics, GatewayClientFactory gatewayClientFactory, Configs configs) {
        this.metrics = metrics;
        this.gatewayClientFactory = gatewayClientFactory;

        this.enableFallback = configs.isFallbackEnabled();
        this.maxAttempts = configs.getMaxAttempts();
        this.backoffMillis = configs.getBackoffMillis();
        this.maxErrors = configs.getMaxErrors();
        
        this.queue = new LinkedBlockingQueue<PaymentEvent>(2048);
        
        int workerCount = configs.getThreadCount();
        boolean useVirtualThreads = configs.isUseVirtualThreads();
        
    	this.executor = creatExecutor(useVirtualThreads, workerCount);
        this.threadLocalClient = ThreadLocal.withInitial(() -> gatewayClientFactory.newGatewayProvider(configs));
        
        for (int i = 0; i < workerCount; i++) {
        	this.executor.submit(() -> threadLocalClient.get());
        }
        
        for (int i = 0; i < workerCount; i++) {
        	this.executor.submit(this::processQueue);
        }
        
    }
    
    private ExecutorService creatExecutor(boolean useVirtualThreads, int workerCount) {
        final AtomicInteger counter = new AtomicInteger(0);
        final ThreadFactory threadFactory = r ->  new Thread(r, "gateway-thread-" + counter.getAndIncrement());
        
        if (useVirtualThreads) {
        	return new ThreadPoolExecutor(
        			workerCount, workerCount,
                    0L, TimeUnit.MILLISECONDS,
                    new LinkedBlockingQueue<>(),
                    Thread.ofVirtual().factory()
            );        
        } else if (workerCount > 1) {
        	return Executors.newFixedThreadPool(workerCount, threadFactory); 
        } else {
        	return Executors.newSingleThreadExecutor(threadFactory);
        }
    }
    

    public PaymentMetrics getMetrics() {
        return metrics;
    }

    public void submit(final ByteBuffer buffer) {
        Instant requestedAt = Instant.now();
        submit(buffer, requestedAt);
    }

    private void submit(final ByteBuffer buffer, Instant requestedAt) {
        PaymentEvent event = new PaymentEvent();
        event.setBuffer(buffer);
        this.submit(event);
 
    }
    
    private void submit(PaymentEvent event) {
    	if (event.errors.getAndIncrement() > maxErrors) {
    		return;
    	}

        try {
			this.queue.put(event);
		} catch (InterruptedException e) {     
			Thread.currentThread().interrupt();
			System.err.println("InterruptedException enquanto aguardando inserir na fila.");
		}
    }
    
    private void processQueue() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                PaymentEvent event = queue.take();
                processPaymentEvent(event);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("Worker thread interrupted, terminating.");
        }
    }


    
    private void processPaymentEvent(PaymentEvent event) {
        try {
            ByteBuffer buffer = event.getBuffer();
            GatewayType type = GatewayType.DEFAULT;
            
            boolean success = this.tryPrimary(buffer);

            if (!success && enableFallback) {
                success = this.tryFallback(buffer);
                type = GatewayType.FALLBACK;
            }

            if (success) {
//                metrics.recordPayment(event, type);
            } else {
                submit(event);
            }
        } catch (Exception e) {
            System.err.println("Unexpected error processing payment event");
            e.printStackTrace();
            submit(event);
        }
    }


    private boolean tryPrimary(ByteBuffer buffer) {
        GatewayClient primary = getCurrentThreadGatewayClientProvider().getPrimary();

        boolean success = false;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
        	success = this.sendRequest(primary, buffer);
        	
        	if (success) {
        		break;
        	}
        	
     
        	if (backoffMillis > 0) {
            	try {
                    Thread.sleep(backoffMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
        	}
        }   
        	
    	return success;
    }
    
    private boolean tryFallback(ByteBuffer buffer) {
        GatewayClient fallback = getCurrentThreadGatewayClientProvider().getFallback();
        return this.sendRequest(fallback, buffer);
    }
    
    private boolean sendRequest(GatewayClient gateway, ByteBuffer buffer) {
    	boolean success = false;
        try {
        	success = gateway.process(buffer);
        } catch (Exception e) {
            System.err.println("Failure sending payment to " + gateway + " gateway");
            e.printStackTrace();
            success = false;
        }    
        return success;
    }
   

	@Override
	public void close() {
		this.gatewayClientFactory.close();
		if (executor != null) {
			executor.shutdown();
			try {
				executor.awaitTermination(1, TimeUnit.MINUTES);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}
	
	private GatewayClientProvider getCurrentThreadGatewayClientProvider() {
		return threadLocalClient.get();
	}

}

