package com.aavishkar.byteurl;

import org.springframework.boot.SpringApplication;

public class TestByteurlApplication {

	public static void main(String[] args) {
		SpringApplication.from(ByteurlApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
