package com.gadatiaamaan.thermaroute.reports;

/** Writes a deviation report from its facts. */
public interface ReportWriter {

    String name();

    String write(Facts facts) throws Exception;
}
