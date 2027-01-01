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
package inetsoft.report;

import inetsoft.report.internal.XNodeMetaTable;
import inetsoft.test.*;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XQuery;
import inetsoft.uql.XRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.jdbc.JDBCQuery;
import inetsoft.uql.util.XSessionService;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.credential.CredentialService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.net.UnknownHostException;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #86230: a query that fails because the host name does not resolve must record a cause that
 * says so. A JDBC driver's root UnknownHostException often carries only the bare host name, which
 * cannot be told apart from any other name by a reader of the cause.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  XSessionManagerUnknownHostTest.JdbcConfig.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class XSessionManagerUnknownHostTest {
   @Configuration
   static class JdbcConfig {
      @Bean
      CredentialService credentialService() throws Exception {
         Constructor<CredentialService> ctor = CredentialService.class.getDeclaredConstructor();
         ctor.setAccessible(true);
         return ctor.newInstance();
      }
   }

   @AfterEach
   void clearCause() {
      XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.remove();
   }

   @Test
   void failedQueryCauseNamesTheUnknownHost() throws Exception {
      // the chain a pooled JDBC connection throws
      Exception failure = new RuntimeException(
         "Failed to initialize pool", new SQLException("The connection attempt failed.",
                                                       new UnknownHostException("db-host")));
      XRepository dataService = mock(XRepository.class);
      when(dataService.execute(any(), any(XQuery.class), any(), any(), anyBoolean(), any()))
         .thenThrow(failure);
      XSessionManager session = new XSessionManager(
         dataService, ConfigurationContext.getContext().getSpringBean(XSessionService.class),
         null);
      session.setCacheData(false);

      JDBCQuery query = new JDBCQuery();
      query.setName("bug86230");
      query.setDataSource(new JDBCDataSource());

      try {
         assertNull(session.getXNodeTableLens(query, new VariableTable(), null, null, null, -1));
         assertEquals("Unknown host: db-host", XNodeMetaTable.LAST_FAILED_QUERY_MESSAGE.get());
      }
      finally {
         session.tearDown();
      }
   }
}
