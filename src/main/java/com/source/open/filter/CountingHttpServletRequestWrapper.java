package com.source.open.filter;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;

public class CountingHttpServletRequestWrapper extends HttpServletRequestWrapper {

    private CountingServletInputStream countingStream;
    private BufferedReader countingReader;
    private long readerBytesRead = 0;

    public CountingHttpServletRequestWrapper(HttpServletRequest request) {
        super(request);
    }

    // Lazy, like getReader() below - calling getInputStream() eagerly in the
    // constructor (for every request, regardless of whether anything ever
    // reads the body) marks the underlying Tomcat request as stream-consumed
    // before Spring's form-urlencoded POST body parsing gets a chance to run,
    // silently emptying out e.g. FileController.getZippedStream()'s bound
    // FileRequest.filecode.
    @Override
    public ServletInputStream getInputStream() throws IOException {
        if (countingStream == null) {
            countingStream = new CountingServletInputStream(super.getInputStream());
        }
        return countingStream;
    }

    // A request body can be read via getInputStream() OR getReader(), never
    // both - without this override, a form/JSON body read via getReader()
    // would always report 0 bytes.
    @Override
    public BufferedReader getReader() throws IOException {
        if (countingReader == null) {
            BufferedReader original = super.getReader();
            countingReader = new BufferedReader(new Reader() {
                @Override
                public int read(char[] cbuf, int off, int len) throws IOException {
                    int read = original.read(cbuf, off, len);
                    if (read > 0) {
                        readerBytesRead += new String(cbuf, off, read).getBytes(StandardCharsets.UTF_8).length;
                    }
                    return read;
                }

                @Override
                public void close() throws IOException {
                    original.close();
                }
            });
        }
        return countingReader;
    }

    public long getBytesRead() {
        return (countingStream != null ? countingStream.getBytesRead() : 0) + readerBytesRead;
    }

    private static class CountingServletInputStream extends ServletInputStream {
        private final ServletInputStream original;
        private long bytesRead = 0;

        public CountingServletInputStream(ServletInputStream original) {
            this.original = original;
        }

        @Override
        public int read() throws IOException {
            int b = original.read();
            if (b != -1) {
                bytesRead++;
            }
            return b;
        }

        @Override
        public int read(byte[] b) throws IOException {
            int count = original.read(b);
            if (count != -1) {
                bytesRead += count;
            }
            return count;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int count = original.read(b, off, len);
            if (count != -1) {
                bytesRead += count;
            }
            return count;
        }

        public long getBytesRead() {
            return bytesRead;
        }

        @Override
        public boolean isFinished() {
            return original.isFinished();
        }

        @Override
        public boolean isReady() {
            return original.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            original.setReadListener(readListener);
        }
    }
}
