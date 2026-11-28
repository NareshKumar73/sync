package com.source.open.filter;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

public class CountingHttpServletResponseWrapper extends HttpServletResponseWrapper {

    private CountingServletOutputStream countingStream;
    private PrintWriter countingWriter;
    private long writerBytesWritten = 0;

    public CountingHttpServletResponseWrapper(HttpServletResponse response) {
        super(response);
    }

    @Override
    public ServletOutputStream getOutputStream() throws IOException {
        if (countingStream == null) {
            countingStream = new CountingServletOutputStream(super.getOutputStream());
        }
        return countingStream;
    }

    // Thymeleaf-rendered pages (/ and /history) write via getWriter(), not
    // getOutputStream() - without this override they'd always report 0 bytes.
    @Override
    public PrintWriter getWriter() throws IOException {
        if (countingWriter == null) {
            Writer original = super.getWriter();
            countingWriter = new PrintWriter(new Writer() {
                @Override
                public void write(char[] cbuf, int off, int len) throws IOException {
                    original.write(cbuf, off, len);
                    writerBytesWritten += new String(cbuf, off, len).getBytes(StandardCharsets.UTF_8).length;
                }

                @Override
                public void flush() throws IOException {
                    original.flush();
                }

                @Override
                public void close() throws IOException {
                    original.close();
                }
            });
        }
        return countingWriter;
    }

    public long getBytesWritten() {
        long streamBytes = countingStream != null ? countingStream.getBytesWritten() : 0;
        return streamBytes + writerBytesWritten;
    }

    private static class CountingServletOutputStream extends ServletOutputStream {
        private final ServletOutputStream original;
        private long bytesWritten = 0;

        public CountingServletOutputStream(ServletOutputStream original) {
            this.original = original;
        }

        @Override
        public void write(int b) throws IOException {
            original.write(b);
            bytesWritten++;
        }

        @Override
        public void write(byte[] b) throws IOException {
            original.write(b);
            bytesWritten += b.length;
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            original.write(b, off, len);
            bytesWritten += len;
        }

        public long getBytesWritten() {
            return bytesWritten;
        }

        @Override
        public boolean isReady() {
            return original.isReady();
        }

        @Override
        public void setWriteListener(WriteListener writeListener) {
            original.setWriteListener(writeListener);
        }
    }
}
