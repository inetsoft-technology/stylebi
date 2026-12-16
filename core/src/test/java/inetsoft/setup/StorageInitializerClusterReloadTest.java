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

package inetsoft.setup;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.util.ContextInitializer;
import inetsoft.storage.*;
import inetsoft.test.*;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.config.InetsoftConfig;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Bug #81982: on an already initialized storage with an upgraded plugin, the cluster plugin
 * reload failed with "Default Ignite instance has already been started" when an earlier setup
 * extension kept a local client (a Spring context with its own cluster) open until the end of
 * {@link StorageInitializer#call()}. The client must be closed before the reload.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("slow")
class StorageInitializerClusterReloadTest {
   /**
    * {@link StorageInitializer#call()} resets the JVM-wide logback context and leaves the root
    * logger at ERROR. Restore the test configuration so that the WARN events that later tests in
    * the same fork capture from their loggers are not dropped (Bug #84342).
    */
   @AfterAll
   static void restoreLogback() throws Exception {
      LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
      context.reset();
      new ContextInitializer(context).autoConfig();
   }

   @BeforeEach
   void setUp() {
      savedHome = ConfigurationContext.getContext().getHome();
      savedSreeHome = System.getProperty("sree.home");
      savedContext = ConfigurationContext.getContext().getApplicationContext();
      savedInitializing = System.getProperty("inetsoftStorageInitializing");
      STORE.clear();
      STORE.computeIfAbsent("sreeProperties", k -> new ConcurrentHashMap<>())
         .put("storage.initialized", "true");
      clients.set(0);
      closed.set(0);
      lastAttributes = null;
      openClient = false;
      active = true;
   }

   @AfterEach
   void tearDown() {
      active = false;
      STORE.clear();
      // StorageInitializer repoints these at its own config directory and clears the context
      ConfigurationContext.getContext().setHome(savedHome);
      ConfigurationContext.getContext().setApplicationContext(savedContext);
      restore("sree.home", savedSreeHome);
      restore("inetsoftStorageInitializing", savedInitializing);
      InetsoftConfig.BOOTSTRAP_INSTANCE = null;
   }

   @Test
   void closesLocalClientBeforeReloadingClusterPlugins(@TempDir Path dir) throws Exception {
      openClient = true;
      assertEquals(0, execute(dir));
      assertEquals(1, clients.get(), "the extension should have opened its local client");
      assertEquals(1, closed.get(), "the local client should be closed exactly once");
      assertEquals(Boolean.FALSE, lastAttributes.get("pluginsInstalled"),
                   "the plugin reload should have run");
      assertNull(lastAttributes.get("client"), "a closed attribute should be removed");
   }

   @Test
   void reloadsClusterPluginsWithoutClient(@TempDir Path dir) throws Exception {
      assertEquals(0, execute(dir));
      assertEquals(0, clients.get());
      assertEquals(Boolean.FALSE, lastAttributes.get("pluginsInstalled"));
   }

   private int execute(Path dir) throws Exception {
      InetsoftConfig cfg = InetsoftConfig.createDefault(dir);
      cfg.getKeyValue().setType(TYPE);
      cfg.getCluster().setSingleNode(true);
      cfg.getCluster().setTcpMembers(new String[] { "127.0.0.1:47500" });
      InetsoftConfig.save(cfg, new File(dir.toFile(), "inetsoft.yaml").toPath());
      System.setProperty("inetsoftStorageInitializing", "true");

      // The test's extension and engine factory are made visible to ServiceLoader only through
      // the context class loader of this call. They are not registered in META-INF/services of
      // the test classes, which other modules load with the real ServiceLoader.
      Path services = Files.createDirectories(dir.resolve("services/META-INF/services"));
      Files.writeString(services.resolve(SetupExtension.class.getName()),
                        ClientExtension.class.getName() + "\n");
      Files.writeString(services.resolve(KeyValueEngineFactory.class.getName()),
                        Factory.class.getName() + "\n");
      Thread thread = Thread.currentThread();
      ClassLoader previous = thread.getContextClassLoader();

      try(URLClassLoader loader = new URLClassLoader(
         new URL[] { dir.resolve("services").toUri().toURL() }, previous))
      {
         thread.setContextClassLoader(loader);
         return new CommandLine(new StorageInitializer()).execute("-c", dir.toString());
      }
      finally {
         thread.setContextClassLoader(previous);
      }
   }

   private static void restore(String key, String value) {
      if(value == null) {
         System.clearProperty(key);
      }
      else {
         System.setProperty(key, value);
      }
   }

   private static final String TYPE = "storageInitializerClusterReloadTest";
   private static final Map<String, Map<String, Object>> STORE = new ConcurrentHashMap<>();
   private static final AtomicInteger clients = new AtomicInteger();
   private static final AtomicInteger closed = new AtomicInteger();
   private static volatile boolean active;
   private static volatile boolean openClient;
   private static volatile Map<String, Object> lastAttributes;
   private String savedHome;
   private String savedSreeHome;
   private String savedInitializing;
   private ApplicationContext savedContext;

   public static class Factory implements KeyValueEngineFactory {
      @Override
      public String getType() {
         return TYPE;
      }

      @Override
      public KeyValueEngine createEngine(InetsoftConfig config) {
         return new Engine();
      }
   }

   private static class Engine implements KeyValueEngine {
      private Map<String, Object> map(String id) {
         return STORE.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
      }

      @Override
      public boolean contains(String id, String key) {
         return map(id).containsKey(key);
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> T get(String id, String key) {
         return (T) map(id).get(key);
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> T put(String id, String key, T value) {
         return (T) map(id).put(key, value);
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> T remove(String id, String key) {
         return (T) map(id).remove(key);
      }

      @Override
      public void deleteStorage(String id) {
         STORE.remove(id);
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> Stream<KeyValuePair<T>> stream(String id) {
         return map(id).entrySet().stream()
            .map(e -> new KeyValuePair<>(e.getKey(), (T) e.getValue()));
      }

      @Override
      public long size(String id) {
         return map(id).size();
      }

      @Override
      public Stream<String> idStream() {
         return STORE.keySet().stream();
      }

      @Override
      public <T> void putAll(String id, Map<String, T> values) {
         map(id).putAll(values);
      }

      @Override
      public void close() {
      }
   }

   /**
    * Inert unless a test of this class is running. Sets the flag that installPlugins sets after
    * an upgraded plugin, and stands in for the enterprise ClientSetupExtension.getClient, which
    * caches a local client (a Spring context with an IgniteCluster) in the attributes.
    */
   public static class ClientExtension implements SetupExtension {
      @Override
      public Context start(Context context) {
         if(active) {
            lastAttributes = context.attributes();
            context.attributes().put("pluginsInstalled", true);
         }

         return context;
      }

      @Override
      public Context afterAssetsInstalled(Context context) {
         if(active && openClient) {
            String home = context.configDirectory().getAbsolutePath();
            System.setProperty("sree.home", home);
            ConfigurationContext.getContext().setHome(home);
            InetsoftConfig.bootstrap();
            AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext();

            try {
               ctx.register(Class.forName("inetsoft.setup.StorageInitializer$ClusterConfig"));
            }
            catch(ClassNotFoundException e) {
               throw new IllegalStateException(e);
            }

            ConfigurationContext.getContext().setApplicationContext(ctx);
            ctx.refresh();
            clients.incrementAndGet();
            context.attributes().put("client", (AutoCloseable) () -> {
               closed.incrementAndGet();
               ctx.close();
            });
         }

         return context;
      }
   }
}
