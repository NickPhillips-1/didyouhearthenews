package com.newsrater.ingest;

/** A lease acquired by one UPDATE. {@code generation} is the fence copied onto the checkpoint. */
public record LeaseTicket(String sourceCode, String holder, long generation) {
}
