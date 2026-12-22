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
package inetsoft.uql.jdbc;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.util.Config;
import inetsoft.uql.util.Drivers;
import inetsoft.util.MessageException;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Element;

import javax.sql.DataSource;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #84903: the read-only option of a JDBC data source.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DefaultConnectionPoolFactoryReadOnlyTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DefaultConnectionPoolFactoryReadOnlyTest {
   private static final String DRIVER = "org.apache.derby.jdbc.EmbeddedDriver";
   private static final String URL = "jdbc:derby:memory:bug84903;create=true";
   private final DefaultConnectionPoolFactory factory = new DefaultConnectionPoolFactory();

   @BeforeAll
   static void createTable() throws Exception {
      Class.forName(DRIVER);

      try(Connection conn = DriverManager.getConnection(URL);
          Statement statement = conn.createStatement())
      {
         statement.execute("CREATE TABLE T (ID INT)");
      }
   }

   @AfterEach
   void closePools() {
      factory.closeAllConnectionsPools();
   }

   @Test
   void theOptionOverridesThePoolProperties() throws Exception {
      JDBCDataSource ds = dataSource();
      ds.setReadOnly(true);
      ds.setPoolProperties(new TreeMap<>(Map.of("autoCommit", "true", "readOnly", "false")));

      try(Connection conn = factory.getConnectionPool(ds, null).getConnection();
          Statement statement = conn.createStatement())
      {
         assertFalse(conn.getAutoCommit());
         assertTrue(conn.isReadOnly());
         SQLException ex = assertThrows(
            SQLException.class, () -> statement.executeUpdate("INSERT INTO T VALUES (1)"));
         assertEquals("25502", ex.getSQLState());
         conn.rollback();
      }
   }

   @Test
   void changingTheOptionUsesAnotherPool() {
      JDBCDataSource ds = dataSource();
      DataSource writable = factory.getConnectionPool(ds, null);
      ds.setReadOnly(true);

      assertNotSame(writable, factory.getConnectionPool(ds, null));
   }

   @Test
   void theTestConnectionPathIsReadOnly() throws Exception {
      JDBCDataSource ds = dataSource();
      ds.setReadOnly(true);

      try(Connection conn = JDBCHandler.connect0(ds, null)) {
         assertTrue(conn.isReadOnly());
         assertFalse(conn.getAutoCommit());
         conn.rollback();
      }
   }

   @Test
   void aDriverThatRejectsTheOptionFailsTheConnection() throws Exception {
      Connection conn = mock(Connection.class);
      doThrow(new SQLException("no read only")).when(conn).setReadOnly(true);

      MessageException ex = assertThrows(
         MessageException.class, () -> JDBCHandler.setReadOnly(conn, dataSource()));
      assertTrue(ex.getMessage().contains("Read-Only Connection"), ex.getMessage());
   }

   @Test
   void aDriverThatRejectsTheOptionNeverGetsAPool() {
      JDBCDataSource ds = dataSource();
      ds.setDriver(RejectingDriver.class.getName());
      ds.setReadOnly(true);

      MessageException ex =
         assertThrows(MessageException.class, () -> factory.getConnectionPool(ds, null));
      assertTrue(ex.getMessage().contains("Read-Only Connection"), ex.getMessage());
   }

   @Test
   void aDriverThatReturnsNoConnectionDoesNotBlameTheOption() {
      JDBCDataSource ds = dataSource();
      ds.setDriver(NoConnectionDriver.class.getName());
      ds.setReadOnly(true);

      assertDoesNotThrow(() -> factory.createDataSourceConfig(ds, false));
   }

   @Test
   void hiveIsRefused() {
      JDBCDataSource ds = dataSource();
      ds.setDriver("org.apache.hive.jdbc.HiveDriver");
      ds.setReadOnly(true);

      assertThrows(MessageException.class, () -> factory.getConnectionPool(ds, null));
      assertThrows(MessageException.class, () -> JDBCHandler.connect0(ds, null));
   }

   @Test
   void aContainerPoolIsRefused() throws Exception {
      JNDIConnectionPoolFactory jndi = new JNDIConnectionPoolFactory();
      Field field = JNDIConnectionPoolFactory.class.getDeclaredField("dataSources");
      field.setAccessible(true);
      DataSource container = mock(DataSource.class);
      @SuppressWarnings("unchecked")
      Map<String, DataSource> dataSources = (Map<String, DataSource>) field.get(jndi);
      dataSources.put("container", container);
      JDBCDataSource ds = dataSource();
      ds.setName("container");

      assertSame(container, jndi.getConnectionPool(ds, null));
      ds.setReadOnly(true);
      assertThrows(MessageException.class, () -> jndi.getConnectionPool(ds, null));
   }

   @Test
   void aLegacyPoolIsRefused() throws Exception {
      SreeEnv.setProperty("jdbc.connection.pool", TomcatConnectionPool.class.getName());

      try {
         LegacyConnectionPoolFactory legacy = new LegacyConnectionPoolFactory();
         JDBCDataSource ds = dataSource();
         assertNotNull(legacy.getConnectionPool(ds, null));
         ds.setReadOnly(true);
         assertThrows(MessageException.class, () -> legacy.getConnectionPool(ds, null));
      }
      finally {
         SreeEnv.remove("jdbc.connection.pool");
      }
   }

   @Test
   void theOptionIsStoredAndIsPartOfTheIdentity() throws Exception {
      JDBCDataSource off = dataSource();
      JDBCDataSource on = (JDBCDataSource) off.clone();
      on.setReadOnly(true);

      assertTrue(parse(write(on)).isReadOnly());
      assertFalse(parse(write(off)).isReadOnly());
      // a data source saved before the option existed
      assertFalse(parse(write(on).replace("readOnly=\"true\"", "")).isReadOnly());

      assertEquals(URL + "__USER__null__DEFDB__null", off.getIdentity());
      assertNotEquals(off.getIdentity(), on.getIdentity());
      assertNotEquals(off, on);
      assertFalse(off.equalsConnection(on));
      assertTrue(on.equalsConnection((JDBCDataSource) on.clone()));
   }

   public static class RejectingDriver implements Driver {
      @Override
      public Connection connect(String url, Properties info) throws SQLException {
         Connection connection = mock(Connection.class);
         doThrow(new SQLException("no read only")).when(connection).setReadOnly(true);
         return connection;
      }

      @Override
      public boolean acceptsURL(String url) {
         return true;
      }

      @Override
      public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
         return new DriverPropertyInfo[0];
      }

      @Override
      public int getMajorVersion() {
         return 1;
      }

      @Override
      public int getMinorVersion() {
         return 0;
      }

      @Override
      public boolean jdbcCompliant() {
         return false;
      }

      @Override
      public java.util.logging.Logger getParentLogger() {
         return null;
      }
   }

   // the driver does not accept the URL
   public static class NoConnectionDriver extends RejectingDriver {
      @Override
      public Connection connect(String url, Properties info) {
         return null;
      }
   }

   private static String write(JDBCDataSource ds) {
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         ds.writeXML(writer);
      }

      return out.toString();
   }

   private static JDBCDataSource parse(String xml) throws Exception {
      Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
         .getDocumentElement();
      JDBCDataSource ds = new JDBCDataSource();
      ds.parseXML(root);
      return ds;
   }

   private static JDBCDataSource dataSource() {
      JDBCDataSource ds = new JDBCDataSource();
      ds.setName("bug84903");
      ds.setDriver(DRIVER);
      ds.setURL(URL);
      ds.setRequireLogin(false);
      return ds;
   }

   @Configuration
   static class Beans {
      @Bean
      public CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }

      @Bean
      public Drivers drivers() {
         Drivers drivers = mock(Drivers.class);
         when(drivers.getDriverClassLoader(anyString(), isNull()))
            .thenReturn(Beans.class.getClassLoader());
         return drivers;
      }

      @Bean
      public Config config() {
         return mock(Config.class);
      }
   }
}
