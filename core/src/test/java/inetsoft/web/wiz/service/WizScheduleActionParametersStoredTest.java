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
package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.sree.RepletRequest;
import inetsoft.sree.schedule.ViewsheetAction;
import inetsoft.web.admin.schedule.ScheduleConditionService;
import inetsoft.web.admin.schedule.model.AddParameterDialogModel;
import inetsoft.web.admin.schedule.model.GeneralActionModel;
import inetsoft.web.wiz.service.WizScheduleService.ActionSpec;
import inetsoft.web.wiz.service.WizScheduleService.ParameterSpec;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Redmine #82563, the creation parameters of an action as the Schedule tab's save stores and
 * reads them, with no stand-in for the save: the request's own parameter model is put on a real
 * {@link RepletRequest} by the portal's {@link ScheduleConditionService#setParameter} (the call
 * {@code ScheduleService.getActionFromModel} makes), written to and parsed from its XML as the
 * stored task is, and read back by {@link ScheduleConditionService#getParameterModelList}.
 *
 * <p>The first version of the parameters left the data type off the value: the request wrote
 * {@code type="null"} for a scalar and read it back as null ({@code __NULL__}); only an array
 * survived. The Schedule page's Add Parameter dialog sets the type on the value as well as on the
 * parameter.</p>
 */
@Tag("core")
class WizScheduleActionParametersStoredTest {
   private static final ScheduleConditionService CONDITIONS = new ScheduleConditionService();

   @Test
   void everyScalarTypeIsStoredWithItsTypeAndValueAndReadsBackAsWritten() throws Exception {
      List<ParameterSpec> written = List.of(
         new ParameterSpec("p_str", "string", false, "hello", null),
         new ParameterSpec("p_int", "integer", false, "42", null),
         new ParameterSpec("p_dbl", "double", false, "1.5", null),
         new ParameterSpec("p_date", "date", false, "2027-03-01", null),
         new ParameterSpec("p_time", "time", false, "08:30:00", null),
         new ParameterSpec("p_ts", "timeInstant", false, "2027-03-01 08:30:00", null),
         new ParameterSpec("p_bool", "boolean", false, "true", null));

      List<ParameterSpec> read = storedAndRead(written);

      assertEquals(written.size(), read.size());

      for(ParameterSpec expected : written) {
         ParameterSpec got = read.stream().filter(p -> p.name().equals(expected.name()))
            .findFirst().orElseThrow();

         assertEquals(expected.type(), got.type(), expected.name() + " type");
         assertEquals(Boolean.FALSE, got.array(), expected.name() + " array is false, not null");
         assertEquals(expected.value(), got.value(), expected.name() + " value");
         assertEquals("value", got.valueType(), expected.name() + " value type");
      }
   }

   @Test
   void anArrayIsStoredAndReadBackAsAnArray() throws Exception {
      List<ParameterSpec> read = storedAndRead(List.of(
         new ParameterSpec("p_arr", "integer", true, List.of("1", "2", "3"), null)));

      ParameterSpec got = read.get(0);
      assertEquals("integer", got.type());
      assertEquals(Boolean.TRUE, got.array());
      assertEquals(List.of("1", "2", "3"), listOf(got.value()),
                   "the array's items come back one by one");
   }

   @Test
   void aDateATimeAndATimeInstantArrayAreStoredAndReadBackItemByItem() throws Exception {
      List<ParameterSpec> read = storedAndRead(List.of(
         new ParameterSpec("a_date", "date", true, List.of("2027-03-01", "2027-03-02"), null),
         new ParameterSpec("a_time", "time", true, List.of("08:30:00", "09:45:00"), null),
         new ParameterSpec("a_ts", "timeInstant", true,
                           List.of("2027-03-01 08:30:00", "2027-03-02 09:45:00"), null)));

      // the request does not keep the parameters in the order they were added
      ParameterSpec date = named(read, "a_date");
      ParameterSpec time = named(read, "a_time");
      ParameterSpec instant = named(read, "a_ts");

      assertEquals("date", date.type());
      assertEquals(List.of("2027-03-01", "2027-03-02"), listOf(date.value()));
      assertEquals("time", time.type());
      assertEquals(List.of("08:30:00", "09:45:00"), listOf(time.value()));
      assertEquals("timeInstant", instant.type());
      assertEquals(List.of("2027-03-01 08:30:00", "2027-03-02 09:45:00"),
                   listOf(instant.value()));

      for(ParameterSpec got : read) {
         assertEquals(Boolean.TRUE, got.array(), got.name() + " is an array");
      }
   }

   @Test
   void aCommaSeparatedTextGivesTheItemsOfAnArray() throws Exception {
      ParameterSpec got = storedAndRead(List.of(
         new ParameterSpec("tags", "string", true, "red,green,blue", null))).get(0);

      assertEquals(Boolean.TRUE, got.array());
      assertEquals(List.of("red", "green", "blue"), listOf(got.value()));
   }

   @Test
   void aScalarWithoutAValueIsRefusedAndAnEmptyTextIsStored() throws Exception {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizScheduleActions.parameters(
            List.of(new ParameterSpec("p", "integer", false, null, null)), 0));
      assertTrue(e.getMessage().contains("'actions[0].parameters[0].value' is required"),
                 e.getMessage());

      ParameterSpec empty = storedAndRead(List.of(
         new ParameterSpec("p_empty", "string", false, "", null))).get(0);
      assertEquals("string", empty.type());
      assertEquals(Boolean.FALSE, empty.array());
      assertEquals("", String.valueOf(empty.value()));
   }

   @Test
   void anArrayOfAnExpressionOrAVariableIsRefusedNamingTheArrayField() {
      for(String kind : List.of("expression", "variable")) {
         String value = "expression".equals(kind) ? "=1+1" : "$(user)";
         IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
            () -> WizScheduleActions.parameters(
               List.of(new ParameterSpec("p", "string", false, "x", null),
                       new ParameterSpec("q", "string", true, value, kind)), 2));

         assertTrue(e.getMessage().contains("'actions[2].parameters[1].array' cannot be true for"),
                    e.getMessage());
         assertTrue(e.getMessage().contains(kind + " value"), e.getMessage());
      }

      // a plain value as an array, and an expression as one value, are still taken
      assertDoesNotThrow(() -> WizScheduleActions.parameters(
         List.of(new ParameterSpec("a", "string", true, List.of("x", "y"), "value"),
                 new ParameterSpec("e", "string", false, "=1+1", "expression")), 0));
   }

   @Test
   void anExpressionAndAVariableAreStoredAsWritten() throws Exception {
      List<ParameterSpec> read = storedAndRead(List.of(
         new ParameterSpec("p_expr", "string", false, "=1+1", "expression"),
         new ParameterSpec("p_var", "string", false, "$(user)", "variable")));

      assertEquals("expression", read.get(0).valueType());
      assertEquals("=1+1", read.get(0).value());
      assertEquals("variable", read.get(1).valueType());
      assertEquals("$(user)", read.get(1).value());
   }

   @Test
   void aReadSentBackThroughTheRequestIsTheSameAndNeverHasANullArray() throws Exception {
      List<ParameterSpec> first = storedAndRead(List.of(
         new ParameterSpec("n", "integer", false, "7", null),
         new ParameterSpec("d", "date", false, "2027-03-01", null),
         new ParameterSpec("l", "string", true, List.of("a", "b"), null)));

      // what a client gets from the read, as JSON and back, is what the request takes
      ObjectMapper mapper = new ObjectMapper();
      List<ParameterSpec> sentBack = mapper.readerForListOf(ParameterSpec.class)
         .readValue(mapper.writeValueAsString(first));
      List<ParameterSpec> second = storedAndRead(sentBack);

      assertEquals(first, second);
      assertFalse(first.stream().anyMatch(p -> p.array() == null));
   }

   /**
    * The parameters of a request put on a real request by the portal's conversion, stored as XML
    * and read back as the read of a task gives them.
    */
   private static List<ParameterSpec> storedAndRead(List<ParameterSpec> specs) throws Exception {
      List<AddParameterDialogModel> models = WizScheduleActions.parameters(specs, 0);
      RepletRequest request = new RepletRequest();
      models.forEach(model -> CONDITIONS.setParameter(model, request));

      StringWriter xml = new StringWriter();
      request.writeXML(new PrintWriter(xml));
      Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)))
         .getDocumentElement();
      RepletRequest stored = new RepletRequest();
      stored.parseXML(root);

      ViewsheetAction action = new ViewsheetAction();
      action.setViewsheetRequest(stored);
      GeneralActionModel model = GeneralActionModel.builder()
         .actionType("ViewsheetAction")
         .actionClass("GeneralActionModel")
         .parameters(CONDITIONS.getParameterModelList(stored))
         .build();

      return WizScheduleActions.specOf(model, action, "Sales/Overview", "global").parameters();
   }

   private static ParameterSpec named(List<ParameterSpec> parameters, String name) {
      return parameters.stream().filter(p -> name.equals(p.name())).findFirst()
         .orElseThrow(() -> new AssertionError("no parameter " + name + " in " + parameters));
   }

   private static List<String> listOf(Object value) {
      if(value instanceof List<?> list) {
         return list.stream().map(String::valueOf).toList();
      }

      return List.of(String.valueOf(value).split(","));
   }
}
