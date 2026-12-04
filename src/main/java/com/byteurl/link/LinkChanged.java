package com.byteurl.link;

/** Plain Spring event published when a link is created, updated, enabled, disabled, or deleted. */
public record LinkChanged(String code) {}
