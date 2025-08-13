package com.brunomad.rb25.server;

import java.io.Closeable;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.brunomad.rb25.payment.PaymentProcessor;
import com.brunomad.rb25.summary.SummaryService;
import com.brunomad.rb25.utils.Constants;
import com.firenio.Options;
import com.firenio.codec.http11.HttpContentType;
import com.firenio.codec.http11.HttpFrame;
import com.firenio.codec.http11.HttpMethod;
import com.firenio.codec.http11.HttpStatus;
import com.firenio.common.Util;
import com.firenio.component.Channel;
import com.firenio.component.ChannelAcceptor;
import com.firenio.component.Frame;
import com.firenio.component.IoEventHandle;
import com.firenio.component.NioEventLoopGroup;

public class FirenioServer implements Closeable {
    private final PaymentProcessor paymentProcessor;
    private final SummaryService summaryService;
    private ChannelAcceptor context;
    
    public FirenioServer(int port, PaymentProcessor paymentProcessor, SummaryService summaryService) throws Exception {
        this.paymentProcessor = paymentProcessor;
        this.summaryService = summaryService;
        this.start(port);
    }
    
    private void start(int port) throws Exception {
	      IoEventHandle eventHandleAdaptor = new IoEventHandle() {
	          @Override
	          public void accept(Channel ch, Frame f) throws Exception {
	        	  FirenioServer.this.process(ch, (HttpFrame) f);
	              ch.writeAndFlush(f);
	          }
	      };
	      Options.setEnableOpenssl(false);
	      Options.setEnableEpoll(true);
	      Options.setEnableUnsafe(true);
	      
	      NioEventLoopGroup group = new NioEventLoopGroup(1);
	      
	      context = new ChannelAcceptor(group, port);
	      context.setIoEventHandle(eventHandleAdaptor);
	      context.addProtocolCodec(new MinimalHttpCodec(paymentProcessor, summaryService));


	      context.bind();	      
	  }
    
    private void process(Channel ch, HttpFrame f) throws Exception {
    	if (HttpMethod.POST == f.getMethod() && Constants.PATH_PAYMENTS.equals(f.getRequestURL())) {
    		ByteBuffer payload = readBuffer(f.getContent());
    		this.paymentProcessor.submit(payload);
      	  	f.setStatus(HttpStatus.C204);
    	} else if (HttpMethod.GET == f.getMethod() && Constants.PATH_PAYMENTS_SUMMARY.equals(f.getRequestURL())) {

        	final Instant from = Optional.ofNullable(f.getRequestParam("from")).map(Instant::parse).orElseGet(() -> Instant.now().minus(1, ChronoUnit.DAYS));
        	final Instant to = Optional.ofNullable(f.getRequestParam("to")).map(Instant::parse).orElseGet(() -> Instant.now().plus(1, ChronoUnit.DAYS));
        	final boolean internal = Optional.ofNullable(f.getRequestParam("internal")).map(Boolean::parseBoolean).orElse(false);
			byte[] summary = this.summaryService.getSummaryAsJsonBytes(from, to, internal);
			
      	  	f.setStatus(HttpStatus.C200);
			f.setContentType(HttpContentType.application_json);
			f.setContent(ch.allocateWithSkipHeader(summary.length));
			f.write(summary);
    	} else {
    		f.setStatus(HttpStatus.C404);
    	}
    	
        ch.writeAndFlush(f);
    }
    
    private ByteBuffer readBuffer(Object content) {
        if (content instanceof com.firenio.buffer.ByteBuf byteBuf) {
            try {
                // Apenas retorna o ByteBuffer original sem copiar
                return byteBuf.nioReadBuffer();
            } finally {
                // Libera o buffer original mesmo em caso de exceção
                byteBuf.release();
            }
        } else if (content instanceof byte[]) {
            return ByteBuffer.wrap((byte[]) content);
        } else {
            throw new IllegalStateException("Unknown content type: " + content.getClass());
        }
    }


	@Override
	public void close() {
		this.paymentProcessor.close();
		this.summaryService.close();
		if (this.context != null) {
			this.context.stop();
		}
		Util.unbind(context);
	}
}