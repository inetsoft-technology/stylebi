/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Bug #85828 regression coverage.
 *
 * A SockJS HTTP transport that long-polls or streams starts an async request and writes its
 * frames (for example the STOMP CONNECTED frame) after the filter chain has returned. GZIPFilter
 * only closes its wrapper when the chain returns, so a small frame written later would sit in the
 * wrapper's pre-gzip buffer and never reach the client. These transports must not be wrapped.
 */
@Tag("core")
class GZIPFilterSockJsPollingTest {
   // content types are those Spring's SockJS transport handlers send
   @ParameterizedTest
   @CsvSource({
      "/vs-events/123/abcdefgh/xhr, application/javascript;charset=UTF-8",
      "/vs-events/123/abcdefgh/xhr_send, text/plain;charset=UTF-8",
      "/vs-events/123/abcdefgh/xhr_streaming, application/javascript;charset=UTF-8",
      "/vs-events/123/abcdefgh/eventsource, text/event-stream;charset=UTF-8",
      "/vs-events/123/abcdefgh/htmlfile, text/html;charset=UTF-8",
      "/vs-events/123/abcdefgh/jsonp, application/javascript;charset=UTF-8"
   })
   void frameWrittenAfterChainReturnsReachesClient(String path, String contentType) throws Exception {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
      request.setServletPath(path);
      request.addHeader("Accept-Encoding", "gzip");
      request.setAsyncSupported(true);
      final HttpServletResponse[] seen = new HttpServletResponse[1];
      FilterChain chain = (req, res) -> {
         seen[0] = (HttpServletResponse) res;
         res.setContentType(contentType);
         req.startAsync(req, res);
      };

      MockHttpServletResponse response = new MockHttpServletResponse();
      new GZIPFilter().doFilter(request, response, chain);

      // the async transport writes the CONNECTED frame after the filter has returned
      byte[] frame = "a[\"CONNECTED\\nversion:1.2\\n\\n\\u0000\"]\n".getBytes(StandardCharsets.UTF_8);
      seen[0].getOutputStream().write(frame);
      seen[0].flushBuffer();

      assertArrayEquals(frame, response.getContentAsByteArray(),
                        "frame written by the async transport must reach the client");
      assertNull(response.getHeader("Content-Encoding"));
   }

   @ParameterizedTest
   @ValueSource(strings = {"/vs-events/123/abcdefgh/info", "/some/page"})
   void otherEndpointsAreStillCompressed(String path) throws Exception {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
      request.setServletPath(path);
      request.addHeader("Accept-Encoding", "gzip");
      FilterChain chain = (req, res) -> {
         res.setContentType("application/json");
         res.getOutputStream().write(new byte[4096]);
      };

      MockHttpServletResponse response = new MockHttpServletResponse();
      new GZIPFilter().doFilter(request, response, chain);

      assertEquals("gzip", response.getHeader("Content-Encoding"));
   }
}
