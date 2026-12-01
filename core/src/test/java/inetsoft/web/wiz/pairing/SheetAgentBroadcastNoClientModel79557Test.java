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
package inetsoft.web.wiz.pairing;

import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.report.composition.execution.AssetQuerySandbox;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.*;
import inetsoft.web.binding.service.VSBindingTreeService;
import inetsoft.web.composer.ws.assembly.WSAssemblyModel;
import inetsoft.web.composer.ws.command.RefreshWorksheetCommand;
import inetsoft.web.composer.ws.joins.InnerJoinService;
import inetsoft.web.viewsheet.model.VSObjectModelFactoryService;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import inetsoft.web.viewsheet.service.CommandDispatcherService;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import inetsoft.web.wiz.worksheet.WorksheetEditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.messaging.MessageHeaders;

import java.awt.Point;
import java.security.Principal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Bug #79557: a visible worksheet assembly the Composer client has no component for (a date
 * range, a mirror date range, a condition) gets no model from {@code WSAssemblyModelFactory}.
 * The agent's worksheet refresh added that null to the {@link RefreshWorksheetCommand}, whose
 * builder threw a NullPointerException after the edit had been applied, so every agent write on
 * such a worksheet was reported as a server error. The refresh must skip it, as the native
 * {@code WorksheetEventUtil.refreshWorksheet} does.
 */
@WizAgentTestSupport
class SheetAgentBroadcastNoClientModel79557Test {
   private static final Principal OWNER = TestPrincipals.user("alice", "host-org");
   private static final String SOCKET_USER = "alice~;~host-org";

   private CommandDispatcherService dispatcher;
   private SheetAgentBroadcastService broadcast;

   @BeforeEach
   void setUp() {
      dispatcher = TestDispatchers.live();
      broadcast = new SheetAgentBroadcastService(dispatcher,
                                                 mock(VSObjectModelFactoryService.class),
                                                 mock(VSBindingTreeService.class),
                                                 mock(CoreLifecycleService.class));
   }

   @Test
   void aVisibleDateRangeIsLeftOutOfTheRefreshAndTheRestIsSent() {
      Worksheet ws = new Worksheet();
      ws.addAssembly(dateRange(ws, "FY2025"));
      ws.addAssembly(variable(ws, "V"));

      assertDoesNotThrow(() -> broadcast.broadcastRefresh(
         pagedWorksheet(ws), SheetType.WORKSHEET, "Worksheet/ws-1", OWNER));

      assertEquals(List.of("V"), sentAssemblyNames());
   }

   @Test
   void aVisibleMirrorDateRangeAndConditionAreLeftOutOfTheRefresh() {
      Worksheet ws = new Worksheet();
      DefaultDateRangeAssembly source = dateRange(ws, "FY2025");
      source.setVisible(false);
      ws.addAssembly(source);

      MirrorDateRangeAssembly mirror =
         new MirrorDateRangeAssembly(ws, "FYM", null, false, source);
      mirror.setPixelOffset(new Point(50, 50));
      ws.addAssembly(mirror);

      DefaultConditionAssembly condition = new DefaultConditionAssembly(ws, "COND1");
      condition.setPixelOffset(new Point(75, 75));
      ws.addAssembly(condition);

      ws.addAssembly(variable(ws, "V"));
      assertTrue(mirror.isVisible() && condition.isVisible());

      assertDoesNotThrow(() -> broadcast.broadcastRefresh(
         pagedWorksheet(ws), SheetType.WORKSHEET, "Worksheet/ws-1", OWNER));

      assertEquals(List.of("V"), sentAssemblyNames());
   }

   @Test
   void anAgentWriteOnAWorksheetHoldingADateRangeSucceeds() throws Exception {
      Worksheet ws = new Worksheet();
      ws.addAssembly(dateRange(ws, "FY2025"));
      ws.addAssembly(variable(ws, "V"));
      RuntimeWorksheet rws = pagedWorksheet(ws);

      SheetSessionService sessions = mock(SheetSessionService.class);
      SheetRuntimeAccess access = mock(SheetRuntimeAccess.class);
      when(sessions.resolve(eq("TOK"), any())).thenReturn(new JoinSession(
         "TOK", "Worksheet/ws-1", SOCKET_USER, SheetType.WORKSHEET, 0L, Long.MAX_VALUE,
         JoinSession.ConnectionMode.PAIRED, null, null, null));
      when(access.getSheetForPairing(any(), any(), any())).thenReturn(rws);
      WorksheetEditService edit = new WorksheetEditService(
         sessions, access, broadcast, mock(SecurityEngine.class), mock(InnerJoinService.class));

      assertDoesNotThrow(() -> edit.apply("TOK", OWNER, e -> {}));

      assertEquals(List.of("V"), sentAssemblyNames());
      assertInstanceOf(DateRangeAssembly.class, ws.getAssembly("FY2025"));
   }

   private List<String> sentAssemblyNames() {
      ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
      verify(dispatcher, atLeastOnce()).convertAndSendToUser(
         eq(SOCKET_USER), eq(CommandDispatcher.COMMANDS_TOPIC), payload.capture(),
         any(MessageHeaders.class));
      List<RefreshWorksheetCommand> refreshes = payload.getAllValues().stream()
         .filter(RefreshWorksheetCommand.class::isInstance)
         .map(RefreshWorksheetCommand.class::cast)
         .toList();
      assertEquals(1, refreshes.size(), "one worksheet refresh is sent");
      return refreshes.get(0).assemblies().stream().map(WSAssemblyModel::getName).toList();
   }

   /** A worksheet whose Composer page is open, so the refresh is sent. */
   private static RuntimeWorksheet pagedWorksheet(Worksheet ws) {
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(rws.getSocketSessionId()).thenReturn("stomp-1");
      when(rws.getSocketUserName()).thenReturn(SOCKET_USER);

      // the variable's model reads its value from the sandbox
      AssetQuerySandbox box = mock(AssetQuerySandbox.class);
      when(box.getVariableTable()).thenReturn(new VariableTable());
      when(rws.getAssetQuerySandbox()).thenReturn(box);
      return rws;
   }

   private static DefaultDateRangeAssembly dateRange(Worksheet ws, String name) {
      DefaultDateRangeAssembly range = new DefaultDateRangeAssembly(ws, name);
      range.setDateRange(new PeriodCondition());
      range.setPixelOffset(new Point(25, 25));
      return range;
   }

   private static DefaultVariableAssembly variable(Worksheet ws, String name) {
      DefaultVariableAssembly v = new DefaultVariableAssembly(ws, name);
      AssetVariable variable = new AssetVariable();
      variable.setName(name);
      v.setVariable(variable);
      v.setPixelOffset(new Point(100, 100));
      return v;
   }
}
