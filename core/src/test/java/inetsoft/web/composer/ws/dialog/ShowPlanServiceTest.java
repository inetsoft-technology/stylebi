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
package inetsoft.web.composer.ws.dialog;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.report.composition.QueryTreeModel.QueryNode;
import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.WorksheetService;
import inetsoft.report.composition.execution.AssetQuery;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.report.composition.execution.CubeQuery;
import inetsoft.test.*;
import inetsoft.uql.asset.TableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.web.portal.controller.database.QueryManagerService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.slf4j.LoggerFactory;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The Query Plan dialog is still served when adding its details fails (Redmine 86314, N-a).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ShowPlanServiceTest {
   @Test
   void returnsThePlainPlanWhenTheDetailsFail() throws Exception {
      QueryNode plan = new QueryNode("J1");
      plan.setDescription("join is not mergeable.");
      plan.setRelation("A INNER_JOIN B");
      plan.setNotes(List.of("a note"));
      QueryNode first = new QueryNode("A");
      first.setDescription("cube");
      plan.addNode(first);
      plan.addNode(new QueryNode("B"));

      // the details of the first child are added, then reading the second one fails
      AssetQuery query = mock(AssetQuery.class);
      when(query.getQueryPlan()).thenReturn(plan);
      AssetQuery child = mock(CubeQuery.class);
      when(query.getChild(0)).thenReturn(child);
      IllegalStateException failure = new IllegalStateException("no second child");
      when(query.getChild(1)).thenThrow(failure);

      WorksheetService worksheetService = mock(WorksheetService.class);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      Worksheet ws = mock(Worksheet.class);
      TableAssembly table = mock(TableAssembly.class);
      when(worksheetService.getWorksheet(eq("id"), any())).thenReturn(rws);
      when(rws.getWorksheet()).thenReturn(ws);
      when(rws.getAssetQuerySandbox()).thenReturn(mock(AssetQuerySandbox.class));
      when(ws.getAssembly("J1")).thenReturn(table);
      when(table.clone()).thenReturn(table);

      Logger logger = (Logger) LoggerFactory.getLogger(ShowPlanService.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);
      QueryNode result;

      try(MockedStatic<AssetQuery> queries = mockStatic(AssetQuery.class)) {
         queries.when(() -> AssetQuery.createAssetQuery(
            any(), anyInt(), any(), anyBoolean(), anyLong(), anyBoolean(), anyBoolean()))
            .thenReturn(query);
         ShowPlanService service =
            new ShowPlanService(worksheetService, mock(QueryManagerService.class));
         result = service.showPlan("id", "J1", null);
      }
      finally {
         logger.detachAppender(appender);
      }

      // the failure was part way: the second child had been asked for
      verify(query).getChild(1);
      assertSame(plan, result);

      for(QueryNode node : new QueryNode[] { plan, first, plan.getNodes()[1] }) {
         assertNull(node.getStepType(), node.getName());
         assertNull(node.getLocation(), node.getName());
         assertNull(node.getKind(), node.getName());
         assertNull(node.getSummary(), node.getName());
         assertNull(node.getReason(), node.getName());
         assertNull(node.getJoinCondition(), node.getName());
         assertNull(node.getOperations(), node.getName());
      }

      assertEquals(List.of("a note"), plan.getNotes());
      assertNull(first.getNotes());
      assertEquals("join is not mergeable.", plan.getDescription());
      assertEquals("A INNER_JOIN B", plan.getRelation());
      assertEquals(2, plan.getNodes().length);

      assertEquals(1, appender.list.size());
      ILoggingEvent event = appender.list.get(0);
      assertTrue(event.getLevel().isGreaterOrEqual(Level.WARN));
      assertEquals(failure.getMessage(), event.getThrowableProxy().getMessage());
   }
}
