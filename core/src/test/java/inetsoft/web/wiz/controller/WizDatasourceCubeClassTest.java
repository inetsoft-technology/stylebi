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
package inetsoft.web.wiz.controller;

import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.XDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.util.Config;
import inetsoft.uql.xmla.XMLADataSource;
import inetsoft.web.admin.content.database.DatabaseTypeService;
import inetsoft.web.admin.content.repository.DatabaseDatasourcesService;
import inetsoft.web.admin.model.NameLabelTuple;
import inetsoft.web.portal.data.DataSourceBrowserService;
import inetsoft.web.portal.data.DataSourceInfo;
import inetsoft.web.portal.data.DatasourcesService;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import inetsoft.web.wiz.model.WizDatasourceEntry;
import inetsoft.web.wiz.service.EndpointCatalogReader;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An XMLA (OLAP cube) data source has a registered query class but no tabular catalog SPI, so the
 * query-class rules alone sort it into the METADATA fall-through default. It must classify
 * {@code CUBE} instead, without changing that default for anything else.
 */
@Tag("core")
class WizDatasourceCubeClassTest {
   /** Positive control: without the explicit XMLA rule this source would come out METADATA. */
   @Test
   void anXmlaDataSourceClassifiesCubeEvenThoughItsQueryClassIsRegistered() throws Exception {
      XMLADataSource xmla = mock(XMLADataSource.class);
      when(xmla.getType()).thenReturn("xmla");

      Config uqlConfig = mock(Config.class);
      when(uqlConfig.getQueryClass("xmla")).thenReturn("inetsoft.uql.xmla.XMLAQuery");
      when(uqlConfig.getClass("xmla", "inetsoft.uql.xmla.XMLAQuery"))
         .thenReturn((Class) Class.forName("inetsoft.uql.xmla.XMLAQuery"));

      assertEquals("CUBE", classify(xmla, uqlConfig));
   }

   /** The query-class rule for the same class is deliberately untouched: it is still the default. */
   @Test
   void theQueryClassFallThroughDefaultIsUnchanged() throws Exception {
      assertEquals("METADATA", WizDatabaseController.classifyQueryClass(
         Class.forName("inetsoft.uql.xmla.XMLAQuery")));
   }

   @Test
   void aJdbcDataSourceStillClassifiesJdbc() throws Exception {
      JDBCDataSource jdbc = mock(JDBCDataSource.class);
      when(jdbc.getType()).thenReturn("jdbc");

      assertEquals("JDBC", classify(jdbc, mock(Config.class)));
   }

   @Test
   void aNonXmlaSourceWithAPlainQueryClassStillFallsThroughToMetadata() throws Exception {
      XDataSource ds = mock(XDataSource.class);
      when(ds.getType()).thenReturn("TEST");

      Config uqlConfig = mock(Config.class);
      when(uqlConfig.getQueryClass("TEST")).thenReturn("java.lang.Object");
      when(uqlConfig.getClass("TEST", "java.lang.Object")).thenReturn((Class) Object.class);

      assertEquals("METADATA", classify(ds, uqlConfig));
   }

   private static String classify(XDataSource dataSource, Config uqlConfig) throws Exception {
      DataSourceInfo info = DataSourceInfo.builder()
         .name("ds1")
         .path("Test/ds1")
         .type(NameLabelTuple.builder().name("DATA_SOURCE").label("ds1").build())
         .createdBy("admin")
         .createdDateLabel("")
         .dateFormat("")
         .editable(true)
         .deletable(true)
         .hasSubFolder(false)
         .build();

      DataSourceBrowserService browserService = mock(DataSourceBrowserService.class);
      when(browserService.getDataSources(anyString(), eq(false), any(), any(Principal.class)))
         .thenReturn(List.of(info));
      when(browserService.getBreadcrumbs(anyString(), eq(true), any(Principal.class)))
         .thenReturn(List.of());

      XRepository xrepository = mock(XRepository.class);
      when(xrepository.getDataSource("Test/ds1")).thenReturn(dataSource);

      WizDatabaseController controller = new WizDatabaseController(
         browserService, mock(DataSourceStatusService.class),
         mock(DatabaseDatasourcesService.class), mock(DatabaseTypeService.class),
         mock(SecurityEngine.class), uqlConfig, xrepository,
         mock(EndpointCatalogReader.class), mock(DatasourcesService.class));

      List<WizDatasourceEntry> entries =
         controller.getDatasourceBrowser("Test", mock(Principal.class)).entries();
      assertEquals(1, entries.size());
      return entries.get(0).annotationClass();
   }
}
