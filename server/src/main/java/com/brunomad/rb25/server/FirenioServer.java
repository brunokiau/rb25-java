package com.brunomad.rb25.server;

import java.io.Closeable;

import com.brunomad.rb25.payment.PaymentProcessor;
import com.brunomad.rb25.summary.SummaryService;
import com.firenio.Options;
import com.firenio.common.Util;
import com.firenio.component.ChannelAcceptor;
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

		Options.setEnableOpenssl(false);
		Options.setEnableEpoll(true);
		Options.setEnableUnsafe(true);

		NioEventLoopGroup group = new NioEventLoopGroup(1);

		context = new ChannelAcceptor(group, port);
		context.addProtocolCodec(new MinimalHttpCodec(paymentProcessor, summaryService));

		context.bind();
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