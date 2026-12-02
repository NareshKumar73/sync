package com.source.open.filter;

import com.source.open.service.NetworkTrafficService;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class TrafficTrackingFilter implements Filter {

    private final NetworkTrafficService trafficService;

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest httpRequest) || !(response instanceof HttpServletResponse httpResponse)) {
            chain.doFilter(request, response);
            return;
        }

        CountingHttpServletRequestWrapper requestWrapper = new CountingHttpServletRequestWrapper(httpRequest);
        CountingHttpServletResponseWrapper responseWrapper = new CountingHttpServletResponseWrapper(httpResponse);

        try {
            chain.doFilter(requestWrapper, responseWrapper);
        } finally {
            if (httpRequest.isAsyncStarted()) {
                // A StreamingResponseBody (e.g. /zip-stream) is written on a
                // separate thread after chain.doFilter() returns here - reading
                // the byte counts now would always see 0 written, silently
                // dropping every async-streamed response from the traffic
                // totals. Defer accounting until the async dispatch actually
                // finishes (this filter isn't re-invoked for the ASYNC dispatch
                // itself, so this is the only hook available).
                httpRequest.getAsyncContext().addListener(new AsyncListener() {
                    @Override
                    public void onComplete(AsyncEvent event) {
                        recordTraffic(httpRequest, requestWrapper, responseWrapper);
                    }

                    @Override
                    public void onTimeout(AsyncEvent event) {
                        recordTraffic(httpRequest, requestWrapper, responseWrapper);
                    }

                    @Override
                    public void onError(AsyncEvent event) {
                        recordTraffic(httpRequest, requestWrapper, responseWrapper);
                    }

                    @Override
                    public void onStartAsync(AsyncEvent event) {
                        // no-op - only relevant if the async context is
                        // restarted, which none of this app's async responses do
                    }
                });
            } else {
                recordTraffic(httpRequest, requestWrapper, responseWrapper);
            }
        }
    }

    private void recordTraffic(HttpServletRequest httpRequest, CountingHttpServletRequestWrapper requestWrapper,
            CountingHttpServletResponseWrapper responseWrapper) {
        String ip = httpRequest.getRemoteAddr();
        trafficService.recordTraffic(ip, requestWrapper.getBytesRead(), responseWrapper.getBytesWritten());
    }
}
