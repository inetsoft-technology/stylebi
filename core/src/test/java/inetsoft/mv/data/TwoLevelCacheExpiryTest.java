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
package inetsoft.mv.data;

import inetsoft.test.*;
import inetsoft.util.FileSystemService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * An entry that was swapped to a file must not be served after its timeout, also when the
 * periodic cleanup has not deleted the file yet. The files are backdated, so no test waits.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class TwoLevelCacheExpiryTest {
   @AfterEach
   void deleteFiles() throws IOException {
      File[] files = directory().listFiles();

      if(files != null) {
         for(File file : files) {
            file.delete();
         }
      }

      directory().delete();
   }

   @Test
   void expiredFileIsAMissAndIsDeletedAfterRestart() throws IOException {
      File file = swapOut(new StringCache(-1L, 10 * MINUTE), "a", 11 * MINUTE);

      assertNull(restarted(10 * MINUTE).get("a"));
      assertFalse(file.exists());
   }

   @Test
   void freshFileSurvivesRestart() throws IOException {
      File file = swapOut(new StringCache(-1L, 10 * MINUTE), "a", 9 * MINUTE);

      assertEquals("value of a", restarted(10 * MINUTE).get("a"));
      assertFalse(file.exists(), "the entry is in memory again");
   }

   @Test
   void shorterEntryTimeoutExpiresTheFileWithoutRestart() throws IOException {
      StringCache cache = new StringCache(MINUTE, 60 * MINUTE);
      File file = swapOut(cache, "a", 2 * MINUTE);

      assertNull(cache.get("a"));
      assertFalse(file.exists());
      assertFalse(cache.isDemoted(file));
   }

   @Test
   void longerEntryTimeoutKeepsTheFile() throws IOException {
      StringCache cache = new StringCache(60 * MINUTE, MINUTE);
      swapOut(cache, "a", 2 * MINUTE);

      assertEquals("value of a", cache.get("a"));
   }

   @Test
   void promotedEntryIsNoLongerMarkedAsDemoted() throws IOException {
      StringCache cache = new StringCache(-1L, 10 * MINUTE);
      File file = swapOut(cache, "a", 0L);
      assertTrue(cache.isDemoted(file));

      assertEquals("value of a", cache.get("a"));
      assertFalse(cache.isDemoted(file));
   }

   @Test
   void bitSetFileIsServedForFiveTimesTheMemoryTimeout() throws IOException {
      BitSetCache cache = new BitSetCache();
      cache.setId(id);
      BitSet bits = new BitSet();
      bits.set(7);

      swapOut(cache, "fresh", bits, 24 * MINUTE);
      BitSet fresh = cache.get("fresh");
      assertNotNull(fresh);
      assertTrue(fresh.get(7));

      swapOut(cache, "expired", bits, 26 * MINUTE);
      assertNull(cache.get("expired"));
   }

   private StringCache restarted(long fileTimeout) {
      StringCache cache = new StringCache(-1L, fileTimeout);
      cache.restartable = true;
      return cache;
   }

   private File swapOut(StringCache cache, String key, long age) throws IOException {
      return swapOut(cache, key, "value of " + key, age);
   }

   /**
    * Adds an entry that goes straight to its file, and sets the time since its last access.
    */
   private <V> File swapOut(TwoLevelCache<String, V> cache, String key, V value, long age)
      throws IOException
   {
      cache.setLimit(0);
      cache.put(key, value);
      assertFalse(cache.containsKey(key), "the entry is still in memory");
      File file = new File(directory(), key + ".tlc");
      assertTrue(file.isFile(), "no file " + file);
      assertTrue(file.setLastModified(System.currentTimeMillis() - age));
      return file;
   }

   private File directory() throws IOException {
      FileSystemService service = FileSystemService.getInstance();
      return new File(service.getFile(service.getCacheDirectory()), id);
   }

   // the cache directory survives between runs
   private final String id = "TwoLevelCacheExpiryTest-" + UUID.randomUUID();
   private static final long MINUTE = 60000L;

   private final class StringCache extends TwoLevelCache<String, String> {
      StringCache(long entryTimeout, long fileTimeout) {
         super(10, 10 * MINUTE);
         setId(id);
         this.entryTimeout = entryTimeout;
         this.fileTimeout = fileTimeout;
      }

      @Override
      public long getEntryTimeout(String key, String value) {
         return entryTimeout;
      }

      @Override
      protected long getL2Timeout() {
         return fileTimeout;
      }

      @Override
      protected boolean isDemoted(File file) {
         return restartable ? file.exists() : super.isDemoted(file);
      }

      @Override
      protected void writeObject(OutputStream output, String value) throws IOException {
         output.write(value.getBytes(StandardCharsets.UTF_8));
      }

      @Override
      protected String readObject(InputStream input) {
         try {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
         }
         catch(IOException e) {
            throw new UncheckedIOException(e);
         }
      }

      // finds the files of an earlier instance, as the REST response cache does
      private boolean restartable;
      private final long entryTimeout;
      private final long fileTimeout;
   }
}
