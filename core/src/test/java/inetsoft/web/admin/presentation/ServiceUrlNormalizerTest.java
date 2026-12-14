/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.web.admin.presentation;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link ServiceUrlNormalizer#normalize}: only a trimmed absolute http(s) URL with a host, and
 * without user info, query or fragment, is accepted.
 */
@Tag("core")
class ServiceUrlNormalizerTest {
   @Test
   void aSafeUrlIsReturnedTrimmed() {
      assertEquals("https://service.example.com/",
                   ServiceUrlNormalizer.normalize(" https://service.example.com/ "));
      assertEquals("http://service.example.com:8080/app/",
                   ServiceUrlNormalizer.normalize("http://service.example.com:8080/app/"));
      assertEquals("https://service.example.com",
                   ServiceUrlNormalizer.normalize("https://service.example.com"));
   }

   @Test
   void theSchemeIsMatchedIgnoringCase() {
      assertEquals("HTTPS://service.example.com/",
                   ServiceUrlNormalizer.normalize("HTTPS://service.example.com/"));
   }

   @Test
   void nullAndBlankAreRejected() {
      assertNull(ServiceUrlNormalizer.normalize(null));
      assertNull(ServiceUrlNormalizer.normalize(""));
      assertNull(ServiceUrlNormalizer.normalize("   "));
   }

   @ParameterizedTest
   @ValueSource(strings = {
      "javascript:alert(1)",          // not http(s)
      "/service/",                    // no scheme and host
      "//evil.example",               // scheme-relative
      "ftp://x.example",              // other scheme
      "https://user@evil.example/",   // user info
      "https://a b.example/",         // whitespace inside
      "https://service.example.com/?next=/x", // query
      "https://service.example.com/#top",     // fragment
      "https:///path",                // no host
      "https://service.example.com" + (char) 0xA0 + "/", // a non-breaking space
      "https://service." + (char) 0x01 + "example.com/", // a control character
      "https://service.example.com/[x" // not a valid URI
   })
   void unsafeUrlsAreRejected(String url) {
      assertNull(ServiceUrlNormalizer.normalize(url), url);
   }
}
