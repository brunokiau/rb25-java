package com.brunomad.rb25.payment;

import java.io.Closeable;
import java.nio.ByteBuffer;

import com.brunomad.rb25.summary.PaymentMetrics;

public interface PaymentProcessor extends Closeable {
    public void close();

	void submit(ByteBuffer payload);

	PaymentMetrics getMetrics();

}
