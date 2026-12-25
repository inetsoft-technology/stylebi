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
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.wiz.model.ApplyWarning;
import inetsoft.web.wiz.model.VisualizationConditionModel.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A base filter leaf naming a column the assembly does not have used to become an inert condition:
 * the call answered "Filter applied" while every row stayed. The check refuses it (naming the field
 * and the real columns), resolves a unique case-insensitive spelling with a warning, and leaves
 * exact, entity-qualified and aggregate leaves alone.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceFilterFieldCheckTest {
   private static ColumnSelection cols(String... names) {
      ColumnSelection sel = new ColumnSelection();

      for(String name : names) {
         ColumnRef col = new ColumnRef(new AttributeRef(null, name));
         col.setDataType(XSchema.STRING);
         sel.addAttribute(col);
      }

      return sel;
   }

   private static ConditionNode leaf(String field, String aggregate) {
      return new ConditionLeaf(null, new ConditionSpec(field, aggregate, null, null, null, false,
         "EQUAL_TO", null, List.of(new ValueSpec("VALUE", "A", null))));
   }

   private static String fieldOf(ConditionNode node) {
      return ((ConditionLeaf) node).getCondition().getField();
   }

   @Test
   void exactFieldIsKeptAsIs() {
      List<ConditionNode> nodes = List.of(leaf("PRODUCT_NAME", null));
      List<ApplyWarning> warnings = new ArrayList<>();

      assertSame(nodes, WizVsService.checkBaseConditionFields(
         nodes, cols("PRODUCT_NAME", "CATEGORY"), warnings));
      assertTrue(warnings.isEmpty());
   }

   @Test
   void unknownFieldIsRefusedNamingFieldAndColumns() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizVsService.checkBaseConditionFields(
            List.of(leaf("NO_SUCH", null)), cols("PRODUCT_NAME", "CATEGORY"), new ArrayList<>()));

      assertTrue(e.getMessage().contains("NO_SUCH"));
      assertTrue(e.getMessage().contains("PRODUCT_NAME"));
      assertTrue(e.getMessage().contains("CATEGORY"));
   }

   @Test
   void displayTitleAndMeasureHeaderAreRefused() {
      ColumnSelection c = cols("PRODUCT_NAME");

      assertThrows(IllegalArgumentException.class, () -> WizVsService.checkBaseConditionFields(
         List.of(leaf("Product Name", null)), c, new ArrayList<>()));
      assertThrows(IllegalArgumentException.class, () -> WizVsService.checkBaseConditionFields(
         List.of(leaf("Sum(SUM_NUMBER_INSTOCK)", null)), c, new ArrayList<>()));
   }

   @Test
   void uniqueCaseInsensitiveMatchIsRewrittenAndReported() {
      List<ApplyWarning> warnings = new ArrayList<>();
      List<ConditionNode> out = WizVsService.checkBaseConditionFields(
         List.of(leaf("product_name", null)), cols("PRODUCT_NAME", "CATEGORY"), warnings);

      assertEquals("PRODUCT_NAME", fieldOf(out.get(0)));
      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).getReason().contains("PRODUCT_NAME"));
   }

   @Test
   void ambiguousCaseInsensitiveMatchIsRefused() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizVsService.checkBaseConditionFields(
            List.of(leaf("name", null)), cols("Name", "NAME"), new ArrayList<>()));

      assertTrue(e.getMessage().contains("Name"));
      assertTrue(e.getMessage().contains("NAME"));
   }

   @Test
   void leavesInsideGroupsAreCheckedAndRewrittenInPlace() {
      ConditionGroup group = new ConditionGroup(null, List.of(leaf("category", null)));
      List<ConditionNode> out = WizVsService.checkBaseConditionFields(
         List.of(group), cols("CATEGORY"), new ArrayList<>());

      assertEquals("CATEGORY", fieldOf(((ConditionGroup) out.get(0)).getItems().get(0)));
      assertThrows(IllegalArgumentException.class, () -> WizVsService.checkBaseConditionFields(
         List.of(new ConditionGroup(null, List.of(leaf("NOPE", null)))), cols("CATEGORY"),
         new ArrayList<>()));
   }

   @Test
   void emptyColumnListSkipsTheCheck() {
      List<ConditionNode> nodes = List.of(leaf("anything", null));

      assertSame(nodes, WizVsService.checkBaseConditionFields(
         nodes, new ColumnSelection(), new ArrayList<>()));
      assertSame(nodes, WizVsService.checkBaseConditionFields(nodes, null, new ArrayList<>()));
   }

   @Test
   void aggregateLeafIsNotChecked() {
      List<ConditionNode> nodes = List.of(leaf("NOT_A_BASE_COLUMN", "Sum"));

      assertSame(nodes, WizVsService.checkBaseConditionFields(
         nodes, cols("PRODUCT_NAME"), new ArrayList<>()));
   }

   @Test
   void aggregateLeafWithUnknownFieldIsRefusedNamingIt() {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
         () -> WizVsService.checkAggregateConditionFields(
            List.of(leaf("NO_SUCH", "Sum")), cols("NUMBER_INSTOCK"), new ArrayList<>()));

      assertTrue(e.getMessage().contains("NO_SUCH"));
      assertTrue(e.getMessage().contains("NUMBER_INSTOCK"));
   }

   @Test
   void aggregateLeafWithCaseMismatchIsRewrittenAndReported() {
      List<ApplyWarning> warnings = new ArrayList<>();
      List<ConditionNode> out = WizVsService.checkAggregateConditionFields(
         List.of(leaf("number_instock", "Sum")), cols("NUMBER_INSTOCK"), warnings);

      assertEquals("NUMBER_INSTOCK", fieldOf(out.get(0)));
      assertEquals(1, warnings.size());
   }

   @Test
   void aggregateCheckKeepsExactLeafAndIgnoresBaseLeaves() {
      List<ConditionNode> nodes = List.of(leaf("NUMBER_INSTOCK", "Sum"), leaf("PRODUCT_NAMEX", null));

      assertSame(nodes, WizVsService.checkAggregateConditionFields(
         nodes, cols("NUMBER_INSTOCK"), new ArrayList<>()));
   }

   @Test
   void baseCheckStillRefusesBaseLeafNextToValidAggregateLeaf() {
      List<ConditionNode> nodes = List.of(leaf("NUMBER_INSTOCK", "Sum"), leaf("PRODUCT_NAMEX", null));

      assertThrows(IllegalArgumentException.class, () -> WizVsService.checkBaseConditionFields(
         nodes, cols("NUMBER_INSTOCK"), new ArrayList<>()));
   }
}
