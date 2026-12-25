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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.DateCondition;
import inetsoft.uql.asset.AbstractTableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.web.wiz.model.VisualizationConditionModel;
import inetsoft.web.wiz.model.WorksheetConstructionModel;
import inetsoft.web.wiz.worksheet.DateInConditionResolver;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * #83612: every Wiz writer of a DATE_IN condition resolves the named range ("Last year") to a
 * {@link DateCondition}. A plain string is replaced by the current instant on every XML read, so
 * "Last year" and "This year" would both read back as the same moment.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class DateInLabelWritersTest {
   private static String name(XCondition cond) {
      return ((DateCondition) cond).getName();
   }

   // ── shared resolver

   @Test
   void resolverReturnsDistinctDateConditionsForDistinctLabels() {
      XCondition last = DateInConditionResolver.resolve(null, "Last year");
      XCondition current = DateInConditionResolver.resolve(null, "This year");

      assertEquals("Last year", name(last));
      assertEquals("This year", name(current));
   }

   @Test
   void resolverMatchesBuiltInNamesCaseInsensitively() {
      assertEquals("Last year", name(DateInConditionResolver.resolve(null, "LAST YEAR")));
   }

   @Test
   void resolverReturnsACloneSoNegationDoesNotLeakAcrossCalls() {
      DateInConditionResolver.resolve(null, "Last year").setNegated(true);

      assertFalse(DateInConditionResolver.resolve(null, "Last year").isNegated());
   }

   @Test
   void resolverRefusesAnUnknownLabelInsteadOfFallingBackToAnotherRange() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> DateInConditionResolver.resolve(null, "Sometime ago"));

      assertTrue(ex.getMessage().contains("Sometime ago"), ex.getMessage());
   }

   @Test
   void resolverRefusesABlankLabel() {
      assertThrows(IllegalArgumentException.class, () -> DateInConditionResolver.resolve(null, " "));
      assertThrows(IllegalArgumentException.class, () -> DateInConditionResolver.resolve(null, null));
   }

   // ── generate-ws pre-filter

   private static WorksheetConstructionModel.Condition filter(Object value, boolean negated) {
      WorksheetConstructionModel.Condition c = new WorksheetConstructionModel.Condition();
      c.setField("order_date");
      c.setOperation("DATE_IN");
      c.setValue(value);
      c.setNegated(negated);
      return c;
   }

   private static AbstractTableAssembly table() {
      AbstractTableAssembly table = mock(AbstractTableAssembly.class);
      when(table.getWorksheet()).thenReturn(new Worksheet());
      return table;
   }

   @Test
   void generateWsFilterResolvesTheLabel() {
      XCondition cond = GenerateWsService.resolveDateInRange(filter("Last year", true),
                                                             table());

      assertEquals("Last year", name(cond));
      assertTrue(cond.isNegated());
   }

   @Test
   void generateWsFilterAcceptsASingleElementList() {

      assertEquals("This year", name(GenerateWsService.resolveDateInRange(
         filter(List.of("This year"), false), table())));
   }

   @Test
   void generateWsFilterRefusesUnknownLabelAndNamesTheField() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> GenerateWsService.resolveDateInRange(filter("Sometime ago", false), table()));

      assertTrue(ex.getMessage().contains("order_date"), ex.getMessage());
   }

   @Test
   void generateWsFilterRefusesTwoLabels() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> GenerateWsService.resolveDateInRange(
            filter(List.of("Last year", "This year"), false), table()));

      assertTrue(ex.getMessage().contains("exactly one"), ex.getMessage());
   }

   // ── viewsheet binding condition

   private static VisualizationConditionModel.ConditionSpec spec(
      boolean negated, VisualizationConditionModel.ValueSpec... values)
   {
      return new VisualizationConditionModel.ConditionSpec(
         "order_date", null, null, null, null, negated, "DATE_IN", null, List.of(values));
   }

   private static VisualizationConditionModel.ValueSpec value(String type, Object value) {
      return new VisualizationConditionModel.ValueSpec(type, value, null);
   }

   @Test
   void viewsheetConditionResolvesTheLabel() {
      XCondition cond = WizVsService.resolveDateInRange(spec(true, value("VALUE", "Last year")), true);

      assertEquals("Last year", name(cond));
      assertTrue(cond.isNegated());
   }

   @Test
   void viewsheetConditionRefusesUnknownLabelAndNamesTheField() {
      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> WizVsService.resolveDateInRange(
            spec(false, value("VALUE", "Sometime ago")), false));

      assertTrue(ex.getMessage().contains("order_date"), ex.getMessage());
   }

   @Test
   void viewsheetConditionRefusesTwoLabelsAndNonValueOperands() {
      assertThrows(IllegalArgumentException.class, () -> WizVsService.resolveDateInRange(
         spec(false, value("VALUE", "Last year"), value("VALUE", "This year")), false));
      assertThrows(IllegalArgumentException.class, () -> WizVsService.resolveDateInRange(
         spec(false, value("EXPRESSION", "x")), false));
   }
}
