package com.example.shop;

import java.util.List;

@interface Route {
	String value();

	String verb() default "";
}

public class Page {

	@Route(value = "/list")
	public List<String> list() {
		return items();
	}

	@Route(value = "/save")
	public void save() {
	}

	private List<String> items() {
		return null;
	}

}
