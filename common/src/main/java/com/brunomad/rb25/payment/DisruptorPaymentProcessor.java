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
import com.lmax.disruptor.BlockingWaitStrategy;
import com.lmax.disruptor.EventFactory;
import com.lmax.disruptor.FatalExceptionHandler;
import com.lmax.disruptor.RingBuffer;
import com.lmax.disruptor.WorkHandler;
import com.lmax.disruptor.WorkerPool;
import com.lmax.disruptor.dsl.Disruptor;
import com.lmax.disruptor.dsl.ProducerType;

public final class DisruptorPaymentProcessor implements Closeable, PaymentProcessor {
    private final PaymentMetrics metrics;
    private final GatewayClientFactory gatewayClientFactory;
    private final Disruptor<PaymentEvent> disruptor;
    private final RingBuffer<PaymentEvent> ringBuffer;
    private final ExecutorService executor;
    private final ThreadLocal<GatewayClientProvider> threadLocalClient;


        
    private final int workerCount;
    private final int maxErrors;
    private final int maxAttempts;
    private final long backoffMillis;
    private final boolean enableFallback;

    public DisruptorPaymentProcessor(PaymentMetrics metrics, GatewayClientFactory gatewayClientFactory, Configs configs) {
        this.metrics = metrics;
        this.gatewayClientFactory = gatewayClientFactory;
                
        this.enableFallback = configs.isFallbackEnabled();
        this.maxAttempts = configs.getMaxAttempts();
        this.backoffMillis = configs.getBackoffMillis();
        this.maxErrors = configs.getMaxErrors();
        this.workerCount = configs.getThreadCount();
        
        final AtomicInteger counter = new AtomicInteger(0);
        final ThreadFactory threadFactory = r ->  new Thread(r, "disruptor-thread-" + counter.getAndIncrement());
 
        EventFactory<PaymentEvent> factory = PaymentEvent::new;
        disruptor = new Disruptor<>(
                factory,
                4096,            // tamanho do ring buffer, potência de 2
                threadFactory,   // thread factory que usa virtual threads
                ProducerType.MULTI,
                new BlockingWaitStrategy() // wait strategy
        );
        
        // Cria array de handlers
        PaymentEventHandler[] handlers = new PaymentEventHandler[workerCount];
        for (int i = 0; i < workerCount; i++) {
            handlers[i] = new PaymentEventHandler();
        }
        
        this.executor = creatExecutor(configs.isUseVirtualThreads(), workerCount);
        this.threadLocalClient = createThreadLocal(workerCount, executor, gatewayClientFactory, configs);
        
        ringBuffer = disruptor.getRingBuffer();


        // Cria WorkerPool para esses handlers
        WorkerPool<PaymentEvent> workerPool = new WorkerPool<>(
                ringBuffer,
                ringBuffer.newBarrier(),
                new FatalExceptionHandler(),
                handlers
            );
        
        
        // Adiciona as sequências do workerPool para controlar a disponibilidade dos slots no ring buffer
        ringBuffer.addGatingSequences(workerPool.getWorkerSequences());

        
        // Inicia worker pool
        workerPool.start(executor);
    }
    
    private static ThreadLocal<GatewayClientProvider> createThreadLocal(int workerCount, ExecutorService executor, GatewayClientFactory gatewayClientFactory, Configs configs) {
    	final ThreadLocal<GatewayClientProvider> tl = ThreadLocal.withInitial(() -> gatewayClientFactory.newGatewayProvider(configs));
    	
        for (int i = 0; i < workerCount; i++) {
        	executor.submit(() -> {
        		System.out.println("Inicializando thread "+ Thread.currentThread().getName() + " threadlocal with gateway provider.");
        		tl.get();	
        	});
        }
        return tl;
    }
    
    private static ExecutorService creatExecutor(boolean useVirtualThreads, int workerCount) {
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
        submitInternal(buffer, false);
    }

    private void submitInternal(final ByteBuffer buffer, boolean complete) {
        long seq = ringBuffer.next();
        try {
        	ByteBuffer completeBuffer = buffer;
        	if (!complete) {
        		completeBuffer = completePayload(buffer);
        	}
            PaymentEvent event = ringBuffer.get(seq);
            event.setBuffer(completeBuffer);
        } finally {
            ringBuffer.publish(seq);
        }
    }
    
    private ByteBuffer completePayload(ByteBuffer buffer) {
    	if (buffer != null) {
    		try {
        		return PaymentDataUtil.create(buffer, Instant.now());
    		} catch (Exception e) {
				return null;
			}
    	}
    	return null;
    }
    
    private void retrySubmit(PaymentEvent event) {
    	if (event.errors.getAndIncrement() <= maxErrors) {
        	submitInternal(event.getBuffer(), true);
    	}
    }
    
    private void processPaymentEvent(PaymentEvent event) {
        try {
            final ByteBuffer buffer = event.getBuffer();

            final ByteBuffer payload = PaymentDataUtil.getJsonBuffer(buffer);
            GatewayType type = GatewayType.DEFAULT;
            
            boolean success = this.tryPrimary(payload);

            if (!success && enableFallback) {
                success = this.tryFallback(payload);
                type = GatewayType.FALLBACK;
            }

            if (success) {
                final long requestedAt = PaymentDataUtil.getRequestedAtMillis(buffer);
                final int valueinCents = PaymentDataUtil.getValueInCents(buffer);
                metrics.recordPayment(requestedAt, valueinCents, type);
            } else {
                retrySubmit(event);
            }
        } catch (Exception e) {
            System.err.println("Unexpected error processing payment event");
            e.printStackTrace();
        }
    }


    private boolean tryPrimary(ByteBuffer payload) {
        GatewayClient primary = getCurrentThreadGatewayClientProvider().getPrimary();

        boolean success = false;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
        	success = this.sendRequest(primary, payload);
        	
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
    
    private boolean tryFallback(ByteBuffer payload) {
        GatewayClient fallback = getCurrentThreadGatewayClientProvider().getFallback();
        return this.sendRequest(fallback, payload);
    }
    
    private boolean sendRequest(GatewayClient gateway, ByteBuffer payload) {
    	boolean success = false;
        try {
        	success = gateway.process(payload);
        } catch (Exception e) {
            System.err.println("Failure sending payment to " + gateway + " gateway");
            e.printStackTrace();
            success = false;
        }    
        return success;
    }
   

	@Override
	public void close() {
		this.disruptor.shutdown();
		this.gatewayClientFactory.close();
	}
	


    private class PaymentEventHandler implements WorkHandler<PaymentEvent> {
  		@Override
		public void onEvent(PaymentEvent event) throws Exception {
			if (event.getBuffer() != null) {
				processPaymentEvent(event);			
			}
		}
    }
    
	private GatewayClientProvider getCurrentThreadGatewayClientProvider() {
		return threadLocalClient.get();
	}

}


