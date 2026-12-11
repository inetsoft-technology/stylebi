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
package inetsoft.web.wiz.worksheet;

import inetsoft.report.composition.RuntimeWorksheet;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.Worksheet;
import inetsoft.web.wiz.pairing.*;
import inetsoft.web.wiz.script.ScriptTarget;
import inetsoft.web.wiz.script.model.ScriptInfo;
import inetsoft.web.wiz.script.model.ScriptTargetInfo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * G2 Task 8: {@link WorksheetScriptService} is the front door that lands
 * {@code worksheetExpression}/{@code worksheetCondition} on
 * {@link WorksheetAgentController}'s existing {@code edit_expression}/{@code edit_condition}
 * ops. Every write here must (1) be refused for a whole-sheet session -- these two kinds have
 * no identity outside their own pane, see {@code PaneScopeServiceTest} -- and (2) go through
 * {@link WorksheetAgentController#edit} and nothing else, so undo/redo and the refresh broadcast
 * stay coherent with every other worksheet mutation.
 */
@WizAgentTestSupport
class WorksheetScriptServiceTest {

   private final Principal agent = TestPrincipals.user("alice", "host-org");
   private final WorksheetEditService editService = mock(WorksheetEditService.class);
   private final WorksheetAgentController worksheetController =
      mock(WorksheetAgentController.class);
   private final SheetAgentBroadcastService broadcast = mock(SheetAgentBroadcastService.class);
   private final WorksheetScriptService service =
      new WorksheetScriptService(editService, worksheetController, broadcast);

   // ---------------------------------------------------------------------------
   // Fixtures
   // ---------------------------------------------------------------------------

   private static JoinSession sessionScopedTo(EditorContext ctx) {
      return new JoinSession("TOK", "Worksheet/ws-1", "alice~;~host-org", SheetType.WORKSHEET,
         0L, Long.MAX_VALUE, JoinSession.ConnectionMode.PAIRED, null, null, ctx);
   }

   private static JoinSession wholeSheetSession() {
      return new JoinSession("TOK", "Worksheet/ws-1", "alice~;~host-org", SheetType.WORKSHEET,
         0L, Long.MAX_VALUE, JoinSession.ConnectionMode.PAIRED, null, null, null);
   }

   /** A worksheet with one table carrying a single existing expression column. */
   private void seedExpressionColumn(String table, String name, String expression, boolean sql)
      throws PairingException
   {
      Worksheet ws = new Worksheet();
      EmbeddedTableAssembly t = TestWorksheets.tableWithColumns(ws, table, "price", "cost");
      ws.addAssembly(t);
      WorksheetMutationSupport.addExpressionColumn(t, name, expression, "double", sql);

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);
   }

   // ---------------------------------------------------------------------------
   // worksheetExpression
   // ---------------------------------------------------------------------------

   @Test
   void writesAnExpressionThroughTheWorksheetEditOp() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      service.write(session, agent, target, "field['price'] - field['cost']");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      EditRequest req = captor.getValue();
      assertEquals("edit_expression", req.op());
      assertEquals("Query1", req.table());
      assertEquals("Margin", req.name());
      assertEquals("field['price'] - field['cost']", req.expression());
      assertNull(req.type(), "type must never change through this pane -- null means unchanged");
   }

   private TableAssembly seedGroupedExpressionTable(String groupCol, String aggCol)
      throws PairingException
   {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      Worksheet ws = editService.resolve("TOK", agent).getWorksheet();
      TableAssembly t = (TableAssembly) ws.getAssembly("Query1");
      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addGroup(new GroupRef(t.getColumnSelection(false).getAttribute(groupCol)));
      ainfo.addAggregate(new AggregateRef(
         t.getColumnSelection(false).getAttribute(aggCol), AggregateFormula.SUM));
      t.setAggregateInfo(ainfo);
      return t;
   }

   @Test
   void refusesAPaneEditOfAnExpressionColumnThatIsNeitherGroupKeyNorAggregateInput()
      throws Exception
   {
      seedGroupedExpressionTable("price", "cost");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "field['price'] * 2"));

      assertTrue(ex.getMessage().contains("Margin") && ex.getMessage().contains("add_mirror"),
                 ex.getMessage());
      verify(worksheetController, never()).editOp(any(), any(), any());
   }

   @Test
   void allowsAPaneEditOfAnExpressionColumnUsedAsGroupKeyOrAggregateInput() throws Exception {
      TableAssembly t = seedGroupedExpressionTable("price", "cost");
      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addGroup(new GroupRef(t.getColumnSelection(false).getAttribute("Margin")));
      t.setAggregateInfo(ainfo);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      service.write(session, agent, target, "field['price'] * 2");

      verify(worksheetController).editOp(eq("TOK"), any(EditRequest.class), eq(agent));

      AggregateInfo asAggregate = new AggregateInfo();
      asAggregate.addGroup(new GroupRef(t.getColumnSelection(false).getAttribute("price")));
      asAggregate.addAggregate(new AggregateRef(
         t.getColumnSelection(false).getAttribute("Margin"), AggregateFormula.SUM));
      t.setAggregateInfo(asAggregate);

      service.write(session, agent, target, "field['price'] * 3");

      verify(worksheetController, times(2)).editOp(eq("TOK"), any(EditRequest.class), eq(agent));
   }

   /**
    * The existing column's {@code sql} flag must be carried through untouched -- {@code sql} is
    * a required primitive on {@code editExpression}, so if this pane silently defaulted it
    * instead of reading the current value, every edit of a SQL expression column would flip it
    * to script (or vice versa).
    */
   @Test
   void preservesTheExistingColumnsSqlFlag() throws Exception {
      seedExpressionColumn("Query1", "Margin", "price + cost", true);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      service.write(session, agent, target, "price - cost");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      assertTrue(captor.getValue().sql(), "a SQL expression column must stay SQL through a text-only edit");
   }

   /**
    * Bug #80462 (C5): editOp only repaints the canvas, so an open Edit Expression dialog kept the
    * old text and its OK silently sent it back over the agent's write. The write must push the
    * new text to the dialog.
    */
   @Test
   void writeToAnExistingExpressionPushesTheTextToTheOpenDialog() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      assertNull(service.write(session, agent, target, "field['cost']"));

      verify(broadcast).broadcastScriptRefresh(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetExpression"), eq("Query1"), eq("Margin"), eq("field['cost']"));
   }

   @Test
   void aConditionWriteDoesNotPushAnExpressionRefresh() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "price");

      service.write(session, agent, target, "> 0");

      verify(worksheetController).editOp(eq("TOK"), any(EditRequest.class), eq(agent));
      verifyNoInteractions(broadcast);
   }

   // ---------------------------------------------------------------------------
   // Pending (Create Expression) session -- Bug #80462
   // ---------------------------------------------------------------------------

   private static EditorContext pendingExpression() {
      return new EditorContext("worksheetExpression", "Query1", "Expression1", null, true);
   }

   private void seedTableWithoutExpressions(String table) throws PairingException {
      Worksheet ws = new Worksheet();
      ws.addAssembly(TestWorksheets.tableWithColumns(ws, table, "price", "cost"));
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);
      when(broadcast.pushScriptRefresh(eq(rws), any(), any(), any(), any(), any(), any()))
         .thenReturn(true);
   }

   private static ScriptTarget pendingTarget() throws PairingException {
      return ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Expression1");
   }

   @Test
   void aPendingWritePushesADraftAndNeverEditsTheWorksheet() throws Exception {
      seedTableWithoutExpressions("Query1");

      var result = service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(),
                                 "field['price'] * 2");

      assertTrue(result.ok());
      assertEquals(Boolean.TRUE, result.pending());
      assertTrue(result.note().contains("clicks OK"), result.note());
      verify(broadcast).pushScriptRefresh(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetExpression"), eq("Query1"), eq("Expression1"),
         eq("field['price'] * 2"));
      verifyNoInteractions(worksheetController);
   }

   /** The push is the only effect, so an undeliverable push must fail loud (C1). */
   @Test
   void aPendingWriteFailsLoudWhenTheDialogCannotBeReached() throws Exception {
      seedTableWithoutExpressions("Query1");
      RuntimeWorksheet rws = editService.resolve("TOK", agent);
      when(broadcast.pushScriptRefresh(eq(rws), any(), any(), any(), any(), any(), any()))
         .thenReturn(false);

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(), "1+1"));

      assertTrue(ex.getMessage().contains("not reachable"), ex.getMessage());
      assertTrue(ex.getMessage().contains("nothing was written"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void aPendingWriteWarnsOnTextThatIsNotJavaScriptButStillPushesIt() throws Exception {
      seedTableWithoutExpressions("Query1");

      var result = service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(),
                                 "CASE WHEN price > 1 THEN 1 END");

      assertEquals(Boolean.TRUE, result.pending());
      assertNotNull(result.warning(), "an unparseable draft is a warning, since it may be SQL");
      assertTrue(result.warning().contains("SQL"), result.warning());
   }

   @Test
   void aPendingWriteRequiresText() throws Exception {
      seedTableWithoutExpressions("Query1");

      assertThrows(PairingException.class,
         () -> service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(), null));
      verifyNoInteractions(worksheetController);
   }

   /**
    * Draft-only is unconditional: another session adding a column of the same name mid-dialog
    * must not turn the pending write into an edit of that unrelated column.
    */
   @Test
   void aPendingWriteStaysDraftOnlyEvenIfAColumnOfThatNameAppearedLater() throws Exception {
      seedExpressionColumn("Query1", "Expression1", "field['price']", false);
      RuntimeWorksheet rws = editService.resolve("TOK", agent);
      when(broadcast.pushScriptRefresh(eq(rws), any(), any(), any(), any(), any(), any()))
         .thenReturn(true);

      var result = service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(), "9");

      assertEquals(Boolean.TRUE, result.pending());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void aPendingReadIsMarkedPendingWithEmptyTextAndAnExplanation() throws Exception {
      seedTableWithoutExpressions("Query1");

      ScriptInfo info = service.read(sessionScopedTo(pendingExpression()), agent, pendingTarget());

      assertEquals("", info.text());
      assertEquals(Boolean.TRUE, info.pending());
      assertTrue(info.note().contains("NOT an empty expression"), info.note());
   }

   @Test
   void aPendingSessionListsOneSyntheticNewTarget() throws Exception {
      seedTableWithoutExpressions("Query1");
      RuntimeWorksheet rws = editService.resolve("TOK", agent);

      List<ScriptTargetInfo> targets = service.list(rws, sessionScopedTo(pendingExpression()));

      assertEquals(1, targets.size());
      ScriptTargetInfo t = targets.get(0);
      assertEquals("worksheetExpression", t.kind());
      assertEquals("Query1", t.assembly());
      assertEquals("Expression1", t.name());
      assertEquals(Boolean.TRUE, t.pending());
      assertTrue(t.label().startsWith("NEW"), t.label());
      assertEquals(pendingTarget().id(), t.id());
   }

   @Test
   void aNonPendingSessionOnTheSameNameStillReadsTheRealColumn() throws Exception {
      seedExpressionColumn("Query1", "Expression1", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Expression1", null));

      ScriptInfo info = service.read(session, agent, pendingTarget());

      assertEquals("field['price']", info.text());
      assertNull(info.pending());
   }

   @Test
   void refusesToChangeTheColumnType() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "x", Map.of("type", "string")));

      assertTrue(ex.getMessage().contains("worksheet-chat"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void refusesToCreateANewExpressionColumnThroughThisPane() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "NewCol", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "NewCol");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "field['price']"));

      assertTrue(ex.getMessage().contains("add_expression_column"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   // ---------------------------------------------------------------------------
   // worksheetCondition
   // ---------------------------------------------------------------------------

   @Test
   void writesAConditionThroughTheWorksheetEditOp() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      service.write(session, agent, target, "> 0");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      EditRequest req = captor.getValue();
      assertEquals("edit_condition", req.op());
      assertEquals("Query1", req.table());
      assertEquals("Price", req.field());
      assertEquals(">", req.operation());
      assertEquals(List.of("0"), req.values());
   }

   @Test
   void parsesBetweenIntoTwoValues() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      service.write(session, agent, target, "BETWEEN 1 AND 10");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      assertEquals("BETWEEN", captor.getValue().operation());
      assertEquals(List.of("1", "10"), captor.getValue().values());
   }

   @Test
   void parsesOneOfIntoACommaSeparatedList() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Region", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Region");

      service.write(session, agent, target, "ONE_OF East, West, North");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      assertEquals("ONE_OF", captor.getValue().operation());
      assertEquals(List.of("East", "West", "North"), captor.getValue().values());
   }

   @Test
   void nullOperatorNeedsNoValue() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      service.write(session, agent, target, "NULL");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      assertEquals("NULL", captor.getValue().operation());
      assertEquals(List.of(), captor.getValue().values());
   }

   @Test
   void refusesAnUnrecognizedConditionOperatorWithARedirect() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "EQUALS 5"));

      assertTrue(ex.getMessage().contains("set_conditions"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   /**
    * The mutation must come from {@code editCondition} alone -- this pins that
    * {@link WorksheetScriptService} never resolves or touches the worksheet runtime itself for a
    * condition write (unlike worksheetExpression, which legitimately reads current state to
    * preserve {@code sql} -- see {@link #preservesTheExistingColumnsSqlFlag}).
    */
   @Test
   void doesNotReimplementTheWriter() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "Price", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      service.write(session, agent, target, "> 0");

      verify(worksheetController).editOp(eq("TOK"), any(EditRequest.class), eq(agent));
      verifyNoMoreInteractions(worksheetController);
      verifyNoInteractions(editService);
   }

   // ---------------------------------------------------------------------------
   // worksheetConditionValue -- stylebi#4654's second review, finding 1. Writes ONLY the value
   // of an EXISTING single-value condition, preserving its operator -- unlike worksheetCondition,
   // which treats the pane's text as a brand-new operator+values pair.
   // ---------------------------------------------------------------------------

   /** A worksheet with one table carrying a single-value condition on the given field. */
   private void seedCondition(String table, String field, String operation, String... values)
      throws PairingException
   {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, table, "price", "cost", field);
      ws.addAssembly(t);
      WorksheetMutationSupport.addFilter(t, field, operation, values);

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);
   }

   @Test
   void writesTheValueAlonePreservingTheExistingOperator() throws Exception {
      seedCondition("Query1", "Price", ">", "0");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      service.write(session, agent, target, "5");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      EditRequest req = captor.getValue();
      assertEquals("edit_condition", req.op());
      assertEquals("Query1", req.table());
      assertEquals("Price", req.field());
      assertEquals(">", req.operation(), "the operator must be preserved, never caller-supplied");
      assertEquals(List.of("5"), req.values());
   }

   /** Bug #81556: an Expression value must stay an Expression, not be stored as a literal. */
   private void seedExpressionCondition(String type, String text) throws PairingException {
      seedCondition("Query1", "Price", "=", "0");
      Worksheet ws = editService.resolve("TOK", agent).getWorksheet();
      inetsoft.uql.asset.TableAssembly t = (inetsoft.uql.asset.TableAssembly) ws.getAssembly("Query1");
      inetsoft.uql.ConditionItem item = (inetsoft.uql.ConditionItem)
         t.getPreConditionList().getConditionList().getItem(0);
      inetsoft.uql.asset.ExpressionValue ev = new inetsoft.uql.asset.ExpressionValue();
      ev.setType(type);
      ev.setExpression(text);
      ((inetsoft.uql.Condition) item.getXCondition()).setValue(0, ev);
   }

   @Test
   void anExpressionValueIsWrittenAsAnExpressionNotALiteral() throws Exception {
      seedExpressionCondition(inetsoft.uql.asset.ExpressionValue.JAVASCRIPT, "1+1");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      service.write(session, agent, target, "2*1");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      EditRequest req = captor.getValue();
      assertEquals("edit_condition_expression", req.op());
      assertEquals("Price", req.field());
      assertEquals("2*1", req.expression());
      assertNull(req.values());
   }

   @Test
   void anExpressionValueReadsBackAsItsText() throws Exception {
      seedExpressionCondition(inetsoft.uql.asset.ExpressionValue.SQL, "1+0");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      assertEquals("1+0", service.read(session, agent, target).text());
   }

   /** Bug #81557: the read says which kind the Expression value is, the dialog's Script/SQL switch. */
   @Test
   void anExpressionValueReadsBackWithItsType() throws Exception {
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));

      seedExpressionCondition(inetsoft.uql.asset.ExpressionValue.SQL, "1+0");
      ScriptInfo sql = service.read(session, agent, target);
      assertEquals("sql", sql.type());
      assertEquals("1+0", sql.text());
      assertNull(sql.pending());

      seedExpressionCondition(inetsoft.uql.asset.ExpressionValue.JAVASCRIPT, "1+1");
      ScriptInfo script = service.read(session, agent, target);
      assertEquals("script", script.type());
      assertEquals("1+1", script.text());
   }

   @Test
   void aLiteralConditionValueReadsBackAsLiteral() throws Exception {
      seedCondition("Query1", "Price", ">", "0");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      assertEquals("literal", service.read(session, agent, target).type());
   }

   /** Bug #81557: a condition that does not exist yet reads as pending, with a note. */
   @Test
   void aConditionValueWithNoConditionYetReadsAsPending() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "price");

      ScriptInfo info = service.read(session, agent, target);

      assertEquals(Boolean.TRUE, info.pending());
      assertEquals("", info.text());
      assertTrue(info.note().contains("NO condition exists yet"), info.note());
      assertNull(info.type());
   }

   /**
    * The load-bearing case: {@code isEqual()} folded into the operator symbol, exactly as
    * {@code editCondition} itself interprets {@code LESS_THAN}/{@code GREATER_THAN} plus that
    * flag -- a naive re-derivation that ignored it would silently turn a {@code <=} into a
    * {@code <} the moment an agent edited the value next to it.
    */
   @Test
   void preservesAnInclusiveComparisonOperator() throws Exception {
      seedCondition("Query1", "Price", "<=", "100");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      service.write(session, agent, target, "50");

      ArgumentCaptor<EditRequest> captor = ArgumentCaptor.forClass(EditRequest.class);
      verify(worksheetController).editOp(eq("TOK"), captor.capture(), eq(agent));
      assertEquals("<=", captor.getValue().operation());
   }

   /**
    * Bug #80600: like {@link #writeToAnExistingExpressionPushesTheTextToTheOpenDialog}, editOp
    * only repaints the canvas, so an open Edit Expression dialog on a condition's value kept the
    * old text until this write also pushed a refresh for it.
    */
   @Test
   void writingAConditionValuePushesTheTextToTheOpenDialog() throws Exception {
      seedCondition("Query1", "Price", ">", "0");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      assertNull(service.write(session, agent, target, "5"));

      verify(broadcast).broadcastScriptRefresh(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetConditionValue"), eq("Query1"), eq("Price"), eq("5"));
   }

   @Test
   void refusesWhenNoConditionExistsYet() throws Exception {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, "Query1", "price", "cost", "Price");
      ws.addAssembly(t);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);

      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "5"));

      assertTrue(ex.getMessage().contains("edit_condition"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   /**
    * The whole reason this kind refuses rather than guesses: {@code BETWEEN} has two value
    * slots, so there is no single "the value" a one-box pane could mean.
    */
   @Test
   void refusesABetweenConditionWithARedirect() throws Exception {
      seedCondition("Query1", "Price", "BETWEEN", "1", "10");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "5"));

      assertTrue(ex.getMessage().contains("BETWEEN"), ex.getMessage());
      assertTrue(ex.getMessage().contains("edit_condition"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void refusesAOneOfConditionWithARedirect() throws Exception {
      seedCondition("Query1", "Region", "ONE_OF", "East", "West");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Region", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Region");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "North"));

      assertTrue(ex.getMessage().contains("ONE_OF"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void refusesANullConditionWithARedirect() throws Exception {
      seedCondition("Query1", "Price", "NULL");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "5"));

      assertTrue(ex.getMessage().contains("NULL"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void readReturnsTheValueAloneWithNoOperatorPrefix() throws Exception {
      seedCondition("Query1", "Price", ">", "0");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      ScriptInfo info = service.read(session, agent, target);

      assertEquals("0", info.text(), "no 'operator ' prefix -- this pane edits the value alone");
   }

   @Test
   void readOfAMultiValueConditionIsAlsoRefused() throws Exception {
      seedCondition("Query1", "Price", "BETWEEN", "1", "10");
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      assertThrows(PairingException.class, () -> service.read(session, agent, target));
   }

   @Test
   void aWholeSheetSessionMayNotWriteAWorksheetConditionValue() throws Exception {
      JoinSession session = wholeSheetSession();
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "5"));

      verifyNoInteractions(worksheetController);
   }

   // ---------------------------------------------------------------------------
   // Pane-scope enforcement -- the point of the exercise
   // ---------------------------------------------------------------------------

   @Test
   void aWholeSheetSessionMayNotWriteAWorksheetExpression() throws Exception {
      JoinSession session = wholeSheetSession();
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "field['price']"));

      assertTrue(ex.getMessage().contains("editor"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void aWholeSheetSessionMayNotWriteAWorksheetCondition() throws Exception {
      JoinSession session = wholeSheetSession();
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "Price");

      assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "> 0"));

      verifyNoInteractions(worksheetController);
   }

   @Test
   void aPaneSessionMayNotWriteADifferentColumnsExpression() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget otherColumn =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "TaxRate");

      assertThrows(PairingException.class,
         () -> service.write(session, agent, otherColumn, "field['price']"));

      verifyNoInteractions(worksheetController);
   }

   @Test
   void refusesASessionJoinedToTheWrongSheetType() throws Exception {
      JoinSession viewsheetSession = new JoinSession("TOK", "Viewsheet/vs-1", "alice~;~host-org",
         SheetType.VIEWSHEET, 0L, Long.MAX_VALUE, JoinSession.ConnectionMode.PAIRED, null, null,
         new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      assertThrows(PairingException.class,
         () -> service.write(viewsheetSession, agent, target, "field['price']"));

      verifyNoInteractions(worksheetController);
   }

   @Test
   void refusesATargetThisServiceDoesNotServe() throws Exception {
      JoinSession session = wholeSheetSession();
      ScriptTarget calcField = ScriptTarget.of(ScriptTarget.Kind.CALC_FIELD, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, calcField, "field['price']"));

      assertTrue(ex.getMessage().contains("calcField"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   // ---------------------------------------------------------------------------
   // list() -- G2 Task 8b: the discovery companion write() always lacked
   // ---------------------------------------------------------------------------

   /** A worksheet with one non-embedded table carrying an existing pre-condition on a field. */
   private static RuntimeWorksheet worksheetWithExpressionAndCondition() {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, "Query1", "price", "cost", "region");
      ws.addAssembly(t);
      WorksheetMutationSupport.addExpressionColumn(t, "Margin", "field['price']", "double", false);
      WorksheetMutationSupport.addFilter(t, "region", ">", "0");

      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      return rws;
   }

   @Test
   void listReturnsEveryTargetForAWholeSheetSession() {
      RuntimeWorksheet rws = worksheetWithExpressionAndCondition();

      List<ScriptTargetInfo> targets = service.list(rws, wholeSheetSession());

      assertTrue(targets.stream().anyMatch(t ->
         "worksheetExpression".equals(t.kind()) && "Margin".equals(t.name())), targets.toString());
      assertTrue(targets.stream().anyMatch(t ->
         "worksheetCondition".equals(t.kind()) && "region".equals(t.name())), targets.toString());
      assertTrue(targets.stream().allMatch(t -> "worksheet".equals(t.hostSheet())), targets.toString());
   }

   @Test
   void listNarrowsToAPaneScopedSessionsOwnGrant() {
      RuntimeWorksheet rws = worksheetWithExpressionAndCondition();
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));

      List<ScriptTargetInfo> targets = service.list(rws, session);

      assertEquals(1, targets.size(), targets.toString());
      assertEquals("Margin", targets.get(0).name());
      assertEquals("worksheetExpression", targets.get(0).kind());
   }

   @Test
   void listReportsTheExpressionColumnsSqlFlag() {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, "Query1", "price", "cost");
      ws.addAssembly(t);
      WorksheetMutationSupport.addExpressionColumn(t, "Margin", "price + cost", "double", true);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);

      List<ScriptTargetInfo> targets = service.list(rws, wholeSheetSession());

      ScriptTargetInfo info = targets.stream()
         .filter(t2 -> "Margin".equals(t2.name())).findFirst().orElseThrow();
      assertEquals(Boolean.TRUE, info.sql());
   }

   // ---------------------------------------------------------------------------
   // read() -- G2 Task 8b: the read-side companion write() always lacked
   // ---------------------------------------------------------------------------

   @Test
   void readReturnsTheExpressionsCurrentText() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      ScriptInfo info = service.read(session, agent, target);

      assertEquals("field['price']", info.text());
   }

   @Test
   void readReturnsTheConditionsCurrentTextFormatted() throws Exception {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, "Query1", "price", "region");
      ws.addAssembly(t);
      WorksheetMutationSupport.addFilter(t, "region", "ONE_OF", "East", "West");
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);

      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "region", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "region");

      ScriptInfo info = service.read(session, agent, target);

      assertEquals("ONE_OF East,West", info.text());
   }

   @Test
   void readOfAFieldWithNoConditionYetReturnsEmptyText() throws Exception {
      Worksheet ws = new Worksheet();
      inetsoft.uql.asset.BoundTableAssembly t =
         TestWorksheets.nonEmbeddedTableWithColumns(ws, "Query1", "price", "region");
      ws.addAssembly(t);
      RuntimeWorksheet rws = mock(RuntimeWorksheet.class);
      when(rws.getWorksheet()).thenReturn(ws);
      when(editService.resolve("TOK", agent)).thenReturn(rws);

      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "region", null));
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "region");

      ScriptInfo info = service.read(session, agent, target);

      assertEquals("", info.text());
   }

   @Test
   void readRefusesAWholeSheetSession() throws Exception {
      JoinSession session = wholeSheetSession();
      ScriptTarget target = ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.read(session, agent, target));

      assertTrue(ex.getMessage().contains("editor"), ex.getMessage());
   }

   // ---------------------------------------------------------------------------
   // SQL/Script mode and return type (Bug #81790) -- dialog drafts, never worksheet writes
   // ---------------------------------------------------------------------------

   private void stubDraftPush(boolean reachable) throws PairingException {
      RuntimeWorksheet rws = editService.resolve("TOK", agent);
      when(broadcast.pushScriptDraft(eq(rws), any(), any(), any(), any(), any(), any(), any(),
                                     any()))
         .thenReturn(reachable);
   }

   @Test
   void modeAndReturnTypeOnAnExistingExpressionAreADraftNotAWorksheetWrite() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      stubDraftPush(true);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      var result = service.write(session, agent, target, null, true, "Integer", Map.of());

      assertEquals(Boolean.TRUE, result.pending());
      assertTrue(result.note().contains("mode SQL"), result.note());
      assertTrue(result.note().contains("return type integer"), result.note());
      verify(broadcast).pushScriptDraft(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetExpression"), eq("Query1"), eq("Margin"), isNull(),
         eq(Boolean.TRUE), eq("integer"));
      verifyNoInteractions(worksheetController);
   }

   @Test
   void modeAndTextOnAPendingExpressionAreDraftedTogether() throws Exception {
      seedTableWithoutExpressions("Query1");
      stubDraftPush(true);

      var result = service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(),
                                 "price * 2", false, null, Map.of());

      assertEquals(Boolean.TRUE, result.pending());
      verify(broadcast).pushScriptDraft(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetExpression"), eq("Query1"), eq("Expression1"),
         eq("price * 2"), eq(Boolean.FALSE), isNull());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void anUnknownReturnTypeIsRefusedNamingTheFieldAndNothingIsPushed() throws Exception {
      seedTableWithoutExpressions("Query1");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(), null,
                             null, "varchar", Map.of()));

      assertTrue(ex.getMessage().contains("return type 'varchar'"), ex.getMessage());
      verifyNoInteractions(worksheetController);
      verify(broadcast, never()).pushScriptDraft(any(), any(), any(), any(), any(), any(), any(),
                                                  any(), any());
   }

   @Test
   void aModeDraftFailsLoudWhenTheDialogCannotBeReached() throws Exception {
      seedTableWithoutExpressions("Query1");
      stubDraftPush(false);

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(sessionScopedTo(pendingExpression()), agent, pendingTarget(), null,
                             true, null, Map.of()));

      assertTrue(ex.getMessage().contains("not reachable"), ex.getMessage());
   }

   @Test
   void aConditionValueTakesTheModeButRefusesAReturnType() throws Exception {
      seedCondition("Query1", "Price", ">", "0");
      stubDraftPush(true);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetConditionValue", "Query1", "Price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION_VALUE, "Query1", "Price");

      var result = service.write(session, agent, target, null, true, null, Map.of());
      assertEquals(Boolean.TRUE, result.pending());
      verify(broadcast).pushScriptDraft(any(RuntimeWorksheet.class), eq("Worksheet/ws-1"),
         eq(agent), eq("worksheetConditionValue"), eq("Query1"), eq("Price"), isNull(),
         eq(Boolean.TRUE), isNull());

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, null, null, "integer", Map.of()));
      assertTrue(ex.getMessage().contains("no return type"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void aWholeConditionRefusesModeAndReturnType() throws Exception {
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetCondition", "Query1", "price", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_CONDITION, "Query1", "price");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, "> 0", true, null, Map.of()));

      assertTrue(ex.getMessage().contains("worksheetExpression or worksheetConditionValue"),
                 ex.getMessage());
      verifyNoInteractions(worksheetController);
   }

   @Test
   void aPlainWriteWithoutTextIsStillRefused() throws Exception {
      seedExpressionColumn("Query1", "Margin", "field['price']", false);
      JoinSession session =
         sessionScopedTo(new EditorContext("worksheetExpression", "Query1", "Margin", null));
      ScriptTarget target =
         ScriptTarget.of(ScriptTarget.Kind.WORKSHEET_EXPRESSION, "Query1", "Margin");

      PairingException ex = assertThrows(PairingException.class,
         () -> service.write(session, agent, target, null, null, null, Map.of()));

      assertTrue(ex.getMessage().contains("text is required"), ex.getMessage());
      verifyNoInteractions(worksheetController);
   }
}
