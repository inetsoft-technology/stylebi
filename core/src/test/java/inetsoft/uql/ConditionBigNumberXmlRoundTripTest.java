/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.uql;

import inetsoft.test.*;
import inetsoft.uql.asset.AssetCondition;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82378: a saved condition value above 2^53 was rounded to a double when the xml was read
 * back (a scalar of type double or decimal, and the items of a one-of list of any numeric type),
 * so the reopened condition matched the neighbouring row. Small and fractional decimals must
 * read back exactly as before.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionBigNumberXmlRoundTripTest {
   private static final String[] TYPES = { XSchema.DOUBLE, XSchema.DECIMAL, XSchema.LONG };

   @ParameterizedTest
   @CsvSource({
      "double,9007199254740993", "double,9007199254740995", "double,9007199254740997",
      "double,-9007199254740995", "double,1152921504606846977",
      "decimal,9007199254740993", "decimal,9007199254740995", "decimal,-9007199254740995",
      "decimal,1152921504606846977",
      "long,9007199254740993", "long,9007199254740995", "long,-9007199254740995",
      "long,1152921504606846977"
   })
   void scalarEqualToSurvivesXml(String type, String text) throws Exception {
      Condition cond = new Condition(type);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(text);

      Condition loaded = roundTrip(cond);
      BigDecimal exact = new BigDecimal(text);

      assertTrue(matches(loaded, type, exact), "reopened value must match " + text);
      assertFalse(matches(loaded, type, exact.add(BigDecimal.ONE)));
      assertFalse(matches(loaded, type, exact.subtract(BigDecimal.ONE)));
      assertEquals(0, exact.compareTo(new BigDecimal(String.valueOf(loaded.getValue(0)))),
                   "stored value read back as " + loaded.getValue(0));
   }

   @ParameterizedTest
   @CsvSource({
      "double,9007199254740993,9007199254740995", "double,9007199254740995,9007199254740997",
      "double,-9007199254740995,-9007199254740997",
      "decimal,9007199254740995,9007199254740997",
      "decimal,-9007199254740993,-9007199254740995",
      "long,9007199254740993,9007199254740995", "long,9007199254740995,9007199254740997",
      "long,-9007199254740995,-9007199254740997"
   })
   void oneOfSurvivesXml(String type, String a, String b) throws Exception {
      Condition cond = new Condition(type);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(new Object[] { item(type, a), item(type, b) });

      Condition loaded = roundTrip(cond);
      BigDecimal ba = new BigDecimal(a);
      BigDecimal bb = new BigDecimal(b);
      BigDecimal between = ba.add(BigDecimal.ONE);

      assertTrue(matches(loaded, type, ba));
      assertFalse(matches(loaded, type, between));
      assertTrue(matches(loaded, type, bb));
      assertFalse(matches(loaded, type, ba.subtract(BigDecimal.ONE)));
      assertFalse(matches(loaded, type, bb.add(BigDecimal.ONE)));
   }

   @ParameterizedTest
   @CsvSource({
      "0.1", "1.10", "100000000", "123456789.123456789", "9007199254740995.5",
      "0.12345678901234567890", "-2.50"
   })
   void smallAndFractionalDecimalKeepsItsText(String text) throws Exception {
      Condition cond = new Condition(XSchema.DECIMAL);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(text);

      Condition loaded = roundTrip(cond);

      assertEquals(text, loaded.getValues().get(0));
      assertEquals(cond, loaded);
      assertEquals(cond.hashCode(), loaded.hashCode());
   }

   @ParameterizedTest
   @CsvSource({
      "double,9007199254740995", "decimal,9007199254740995", "long,9007199254740995",
      "double,5", "decimal,5", "long,5", "double,1.5", "decimal,1.5"
   })
   void scalarEqualsAndHashCodeSurviveXml(String type, String text) throws Exception {
      Condition cond = new Condition(type);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue(XSchema.LONG.equals(type) ? (Object) Long.valueOf(text) : text);

      Condition loaded = roundTrip(cond);

      assertEquals(cond, loaded);
      assertEquals(loaded, cond);
      assertEquals(cond.hashCode(), loaded.hashCode());
   }

   @ParameterizedTest
   @CsvSource({ "double", "decimal", "long" })
   void betweenPairIsExact(String type) throws Exception {
      Condition cond = new Condition(type);
      cond.setOperation(XCondition.BETWEEN);
      cond.addValue(item(type, "9007199254740993"));
      cond.addValue(item(type, "9007199254740999"));

      Condition loaded = roundTrip(cond);

      assertTrue(matches(loaded, type, new BigDecimal("9007199254740993")));
      assertTrue(matches(loaded, type, new BigDecimal("9007199254740996")));
      assertTrue(matches(loaded, type, new BigDecimal("9007199254740999")));
      assertFalse(matches(loaded, type, new BigDecimal("9007199254740992")));
      assertFalse(matches(loaded, type, new BigDecimal("9007199254741000")));
      assertEquals(cond, loaded);
   }

   @Test
   void smallDecimalOneOfKeepsItsText() throws Exception {
      Condition cond = new Condition(XSchema.DECIMAL);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(new Object[] { "0.1", "1.10", "100000000" });

      Object[] items = (Object[]) roundTrip(cond).getValues().get(0);

      assertArrayEquals(new Object[] { "0.1", "1.10", "100000000" }, items);
   }

   @Test
   void conditionListRoundTripIsExact() throws Exception {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("9007199254740995");
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(new AttributeRef("e", "a"), cond, 0));

      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      list.writeXML(pw);
      pw.flush();

      ConditionList loaded = new ConditionList();
      loaded.parseXML(parse(sw.toString()));
      Condition back = (Condition) loaded.getConditionItem(0).getXCondition();

      assertTrue(matches(back, XSchema.DOUBLE, new BigDecimal("9007199254740995")));
      assertFalse(matches(back, XSchema.DOUBLE, new BigDecimal("9007199254740996")));
   }

   @Test
   void assetConditionRoundTripIsExact() throws Exception {
      AssetCondition cond = new AssetCondition(XSchema.DOUBLE);
      cond.setOperation(XCondition.EQUAL_TO);
      cond.addValue("9007199254740995");

      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      cond.writeXML(pw);
      pw.flush();
      AssetCondition loaded = new AssetCondition();
      loaded.parseXML(parse(sw.toString()));

      assertTrue(loaded.evaluate(new BigDecimal("9007199254740995")));
      assertFalse(loaded.evaluate(new BigDecimal("9007199254740996")));
   }

   @Test
   void textOperatorsStayStrings() throws Exception {
      for(String type : TYPES) {
         for(int op : new int[] { XCondition.STARTING_WITH, XCondition.CONTAINS,
                                  XCondition.LIKE })
         {
            Condition cond = new Condition(type);
            cond.setOperation(op);
            cond.addValue("90071%");

            Condition loaded = roundTrip(cond);
            assertEquals("90071%", loaded.getValue(0), type + " op " + op);
         }
      }
   }

   @Test
   void smallAndPlainValuesStillWork() throws Exception {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(new Object[] { new BigDecimal("1.5"), new BigDecimal("42") });

      Condition loaded = roundTrip(cond);

      assertTrue(loaded.evaluate(1.5));
      assertTrue(loaded.evaluate(42.0));
      assertFalse(loaded.evaluate(2.0));
   }

   private static Object item(String type, String text) {
      return XSchema.LONG.equals(type) ? (Object) Long.valueOf(text) : new BigDecimal(text);
   }

   private static boolean matches(Condition cond, String type, BigDecimal exact) {
      return cond.evaluate(XSchema.LONG.equals(type) ? (Object) exact.longValueExact() : exact);
   }

   private static Condition roundTrip(Condition cond) throws Exception {
      StringWriter sw = new StringWriter();
      PrintWriter pw = new PrintWriter(sw);
      cond.writeXML(pw);
      pw.flush();
      Condition loaded = new Condition();
      loaded.parseXML(parse(sw.toString()));
      return loaded;
   }

   private static org.w3c.dom.Element parse(String xml) throws Exception {
      Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
      return doc.getDocumentElement();
   }
}
