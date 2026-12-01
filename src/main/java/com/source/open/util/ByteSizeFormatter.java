package com.source.open.util;

import java.util.Locale;

/**
 * Shared "1.5 MB"-style formatter, previously copy-pasted identically in
 * PageController and TransferHistory. Locale.ROOT is explicit - without it,
 * String.format uses the JVM's default locale, which renders "25,0 GB" in a
 * comma-decimal locale (the same bug class fixed for SystemMetricsService's
 * CPU percentage earlier this session).
 */
public final class ByteSizeFormatter {

	private ByteSizeFormatter() {
	}

	public static String format(long size) {
		if (size <= 0) {
			return "0 B";
		}
		if (size < 1024) {
			return size + " B";
		}
		int z = (63 - Long.numberOfLeadingZeros(size)) / 10;
		return String.format(Locale.ROOT, "%.1f %sB", (double) size / (1L << (z * 10)), " KMGTPE".charAt(z));
	}
}
