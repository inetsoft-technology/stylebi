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
package inetsoft.web.viewsheet.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.Side;
import inetsoft.web.binding.handler.VSAssemblyInfoHandler;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * What the browser gets for a KPI card, and that a normal text gets nothing new.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = BaseTestConfiguration.class, initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSTextModelCardTest {
   @BeforeEach
   void setUp() {
      vs = new Viewsheet();
      vs.getVSAssemblyInfo().setName("vs1");
      text = new TextVSAssembly(vs, "Text1");
      vs.addAssembly(text);
      info().setVizMark(VizMark.MODERN_LIGHT);
      info().setPixelSize(new Dimension(220, 100));
      when(rvs.getViewsheet()).thenReturn(vs);
   }

   @ParameterizedTest
   @CsvSource({ "New MRR, false", "New MRR, true", "='a', false", "'', false", "$(p), true", "$(p), false" })
   void aNormalTextHasTheFieldsItHad(String value, boolean runtime) {
      text.setTextValue(value);

      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT, VizMark.MODERN_DARK }) {
         info().setVizMark(mark);
         assertEquals(FIELDS, fields(model(runtime)));
      }
   }

   @ParameterizedTest
   @EnumSource(VizMark.class)
   void aCardHasItsLookAndItsPieces(VizMark mark) {
      info().setVizMark(mark);
      KpiCard card = card();
      card.setStripes(List.of(Side.RIGHT, Side.TOP));
      card.setStripeWidth(6);
      card.setAccent(new Color(0x336699));
      info().setPadding(new Insets(1, 2, 3, 4));
      VSFormat user = info().getFormat().getUserDefinedFormat();
      user.setBordersValue(new Insets(4097, 4097, 4097, 4097));
      user.setBorderColorsValue(new BorderColors(Color.RED, Color.RED, Color.RED, Color.RED));
      user.setRoundCornerValue(8);

      JsonNode model = model(true);

      assertTrue(model.path("kpiCard").booleanValue());
      JsonNode look = model.path("cardLook");
      assertEquals(List.of("top", "right"), strings(look.path("stripes")));
      assertEquals(6, look.path("stripeWidth").asInt());
      assertEquals("#336699", look.path("stripeColor").asText().toLowerCase(Locale.ROOT));
      assertEquals(7, look.path("innerCorner").asInt());
      assertEquals(List.of(7, 2, 3, 10), insets(look.path("padding")),
                   "padding and stripes, without the border");
      assertTrue(model.path("richTitle").isObject());
      assertEquals(220 - 2 - 2 - 10, info().getRichTitleLaneWidth(220));
      assertTrue(model.path("richTitleSpoken").asText().contains("Sales"));
   }

   @Test
   void theBackgroundIsTheFillOfTheCard() {
      card();
      info().getFormat().getUserDefinedFormat().setBackgroundValue("0x102030");
      info().getFormat().getUserDefinedFormat().setAlphaValue(50);
      assertBackground();

      info().getKpiCard().setTinted(true);
      String tinted = assertBackground();

      info().getFormat().getUserDefinedFormat().setAlphaValue(100);
      assertNotEquals(tinted, assertBackground());
   }

   private String assertBackground() {
      Color fill = info().getCardBox().fill();
      String background = model(true).path("objectFormat").path("background").asText();
      String[] parts = background.replaceAll("rgba\\(|\\)", "").split(",");
      assertEquals(4, parts.length, background);
      assertEquals(fill.getRed(), Integer.parseInt(parts[0]));
      assertEquals(fill.getGreen(), Integer.parseInt(parts[1]));
      assertEquals(fill.getBlue(), Integer.parseInt(parts[2]));
      assertEquals(fill.getAlpha() / 255d, Double.parseDouble(parts[3]), 0.005);
      return background;
   }

   @Test
   void aCardWithoutAFillHasNoBackground() {
      card();
      assertNull(info().getCardBox().fill(), "premise: no fill");
      assertEquals("", model(true).path("objectFormat").path("background").asText());
   }

   @Test
   void theCardIsLaidOutAtItsDrawnWidth() {
      card();
      int own = model(true).path("richTitle").path("width").asInt();
      info().setLayoutSize(new Dimension(440, 200));

      JsonNode model = model(true);

      assertEquals(own + 220, model.path("richTitle").path("width").asInt());
      assertEquals(440, model.path("objectFormat").path("width").asInt());
      assertEquals(200, model.path("objectFormat").path("height").asInt());
   }

   @Test
   void anUnmarkedCardIsSentAsText() {
      card();
      info().setVizMark(null);

      JsonNode model = model(false);

      Set<String> expected = new TreeSet<>(FIELDS);
      expected.add("kpiCard");
      assertEquals(expected, fields(model), "a card is still told from a text");
   }

   // waits for lane A: the text of a card is its flattened pieces
   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void theTextOfACardIsItsFlattenedPieces(boolean marked) {
      card();
      info().setTextValue("stored text");
      info().setAutoSizeValue(true);
      info().setUrlValue(true);
      info().setUrl(true);
      info().setVizMark(marked ? VizMark.MODERN_LIGHT : null);

      JsonNode model = model(false);

      assertTrue(model.path("text").asText().startsWith("Sales"), model.path("text").asText());
      assertFalse(model.path("text").asText().contains("stored text"));
      assertFalse(model.path("autoSize").booleanValue());
      assertFalse(model.path("url").booleanValue());
      assertFalse(model.path("shadow").booleanValue());
      assertFalse(model.path("presenter").booleanValue());
   }

   @Test
   void onlyADrawnCardListsItsTexts() {
      VSAssemblyInfoHandler handler = mock(VSAssemblyInfoHandler.class, CALLS_REAL_METHODS);
      assertNull(handler.getLocalizationComponents(text), "a normal text has no children");

      card();
      assertArrayEquals(handler.getLocalizationRows(text).keySet().toArray(),
                        handler.getLocalizationComponents(text));
      assertTrue(List.of(handler.getLocalizationComponents(text)).contains("Run.label"));

      info().setVizMark(null);
      assertNull(handler.getLocalizationComponents(text));
   }

   private KpiCard card() {
      KpiCard card = new KpiCard();
      card.setLabel("Sales");
      info().setKpiCard(card);
      info().setRichTitle(KpiCardLayouts.build(card));
      return card;
   }

   private JsonNode model(boolean runtime) {
      when(rvs.isRuntime()).thenReturn(runtime);
      return new ObjectMapper().valueToTree(new VSTextModel(text, rvs));
   }

   private static Set<String> fields(JsonNode model) {
      Set<String> names = new TreeSet<>();
      model.fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static List<String> strings(JsonNode array) {
      return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
   }

   private static List<Integer> insets(JsonNode insets) {
      return List.of(insets.path("top").asInt(), insets.path("left").asInt(),
                     insets.path("bottom").asInt(), insets.path("right").asInt());
   }

   private TextVSAssemblyInfo info() {
      return (TextVSAssemblyInfo) text.getVSAssemblyInfo();
   }

   // the fields of a text before there were cards
   private static final Set<String> FIELDS = new TreeSet<>(Set.of(
      "absoluteName", "actionNames", "active", "activeStates", "adhocFilterEnabled",
      "advancedStatus", "assemblyAnnotationModels", "autoSize", "breakAll", "container",
      "containerType", "cubeType", "customTooltipString", "dataAnnotationModels", "dataTip",
      "dataTipAlpha", "defaultAnnotationContent", "description", "drillTip", "emptyBinding",
      "enabled", "expressionText", "externalUrls", "genTime", "grouped", "hasCondition",
      "hasDynamic", "hasOnClick", "hyperlinks", "inEmbeddedViewsheet", "objectFormat",
      "objectType", "padding", "parameters", "popAlpha", "popComponent", "popLocation",
      "presenter", "script", "scriptEnabled", "shadow", "sheetMaxMode", "sourceType", "text",
      "tooltipVisible", "url", "visible", "vizDark", "vizDensity", "vizModern", "worksheetCube"));
   private Viewsheet vs;
   private TextVSAssembly text;
   private final RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
}
