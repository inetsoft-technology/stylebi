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
package inetsoft.uql.rest.json;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.rest.HttpResponse;
import inetsoft.util.FileSystemService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The response files of the REST cache survive a restart on purpose, but only for
 * "rest.cache.timeout.millis" since the last use of the response.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
class HttpResponseCacheExpiryTest {
   @BeforeEach
   void setTimeout() {
      oldTimeout = SreeEnv.getProperty(TIMEOUT);
      SreeEnv.setProperty(TIMEOUT, "600000");
   }

   @AfterEach
   void restoreTimeout() {
      if(file != null) {
         file.delete();
      }

      // the cache would stay on for every other class that runs in this JVM
      if(oldTimeout == null) {
         SreeEnv.remove(TIMEOUT);
      }
      else {
         SreeEnv.setProperty(TIMEOUT, oldTimeout);
      }
   }

   @Test
   void expiredResponseIsNotServedAfterRestart() throws Exception {
      swapOut(new HttpResponseCache(), 660000L);

      assertNull(new HttpResponseCache().get(key, true, -1L));
      assertFalse(file.exists());
   }

   @Test
   void expiredResponseIsNotServedByTheSameProcess() throws Exception {
      HttpResponseCache cache = new HttpResponseCache();
      swapOut(cache, 660000L);

      assertNull(cache.get(key, true, -1L));
      assertFalse(file.exists());
   }

   @Test
   void freshResponseIsServedAfterRestart() throws Exception {
      swapOut(new HttpResponseCache(), 540000L);

      HttpResponse response = new HttpResponseCache().get(key, true, -1L);
      assertNotNull(response);
      assertEquals("[1]", new String(response.getResponseBodyAsStream().readAllBytes()));
   }

   /**
    * Adds a response that goes straight to its file, and sets the time since its last use.
    */
   private void swapOut(HttpResponseCache cache, long age) throws IOException {
      HttpResponse response = mock(HttpResponse.class);
      when(response.getResponseBodyAsStream())
         .thenReturn(new ByteArrayInputStream("[1]".getBytes()));
      when(response.getResponseHeaders()).thenReturn(Map.of());
      when(response.getResponseStatusCode()).thenReturn(200);
      cache.setLimit(0);
      cache.putResponse(key, response);

      FileSystemService service = FileSystemService.getInstance();
      File dir = new File(service.getFile(service.getCacheDirectory()), "RestResponseCache");
      file = new File(dir, key + ".tlc");
      assertTrue(file.isFile(), "no file " + file);
      assertTrue(file.setLastModified(System.currentTimeMillis() - age));
   }

   private static final String TIMEOUT = "rest.cache.timeout.millis";
   // the files survive between runs, so every test uses its own key
   private final String key = UUID.randomUUID().toString().replace("-", "");
   private String oldTimeout;
   private File file;
}
