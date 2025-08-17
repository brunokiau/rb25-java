package com.brunomad.rb25.payment;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicInteger;

public class PaymentEvent {
	private ByteBuffer buffer;
	public final AtomicInteger errors = new AtomicInteger();
    
	public void setBuffer(ByteBuffer buffer) {
        this.buffer = buffer;		
	}
	
	public ByteBuffer getBuffer() {
		return this.buffer;
	}
	
	@Override
	public String toString() {
		StringBuilder s = new StringBuilder();
		s.append("Errors=").append(errors.get());
		s.append(" buffer=");
		if (buffer == null) {
			s.append("null");
		} else {
			s.append(buffer);
		}
		return s.toString();
	}


}

