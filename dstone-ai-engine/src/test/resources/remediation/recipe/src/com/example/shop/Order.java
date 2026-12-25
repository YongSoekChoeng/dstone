package com.example.shop;

import java.math.BigDecimal;

public class Order {

	private BigDecimal total;

	// 금액 비교
	public boolean same(BigDecimal other) {
		return  total.equals(other);   // 끝 주석
	}

	public boolean notSame(BigDecimal other) {
		return !total.equals(other);
	}

	public boolean samePrice(Price a, Price b) {
		return a.equals(b);
	}

	public boolean sameText(String a, String b) {
		return a.equals(b);
	}

	public boolean done(BigDecimal other) {
		return total.compareTo(other) == 0;
	}

	public boolean unknown(Missing a, Missing b) {
		return a.equals(b);
	}

}
