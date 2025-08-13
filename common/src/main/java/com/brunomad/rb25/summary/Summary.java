package com.brunomad.rb25.summary;

import java.math.BigDecimal;
import java.math.RoundingMode;

public class Summary {
    private final long totalRequests;
    private final long totalAmount;

    public Summary(long totalRequests, long totalAmount) {
        this.totalRequests = totalRequests;
        this.totalAmount = totalAmount;
    }

    public long getTotalRequests() {
        return totalRequests;
    }
    
    public long getTotalAmount() {
    	return totalAmount;
    }

    public BigDecimal getTotalAmountAsBigDecimal() {
    	return BigDecimal.valueOf(totalAmount)
    			.movePointLeft(2) // divide por 100
    			.setScale(2, RoundingMode.HALF_UP);
    }
    
    public String getTotalAmountFormatted() {
        return getTotalAmountAsBigDecimal().toPlainString();
    }
}
