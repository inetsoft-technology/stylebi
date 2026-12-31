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
package inetsoft.web.composer.vs.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.script.viewsheet.TitleRunScriptFixture;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.web.composer.model.vs.TextPropertyDialogModel;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * The dialog of a text that is no card reads and writes as it did before cards had a form. The
 * file was written by the code of that time.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome(importResources = "/inetsoft/graph/GraphRenderTest.zip")
@Tag("core")
@Tag("integration")
class TextDialogUnchangedTest {
   @Test
   void theModelAndWhatOkStores() throws Exception {
      TextPropertyDialogService service = new TextDialogServices(context).text;
      StringBuilder out = new StringBuilder();

      for(VizMark mark : new VizMark[] { null, VizMark.MODERN_LIGHT }) {
         for(String kind : List.of("static", "parameter", "expression", "bound", "weighted",
                                   "dynamic column", "auto size", "url"))
         {
            String name = "Text" + (sheet.vs().getAssemblies().length + 1);
            String title = kind + (mark == null ? " classic" : " light");
            add(name, kind, mark);
            JsonNode model = read(service, name);
            append(out, title + " model", withoutTables(model));
            write(service, name, model);
            append(out, title + " unchanged", xml(name));

            ((ObjectNode) model.path("dataOutputPaneModel")).put("num", "3").put("magnitude", 1000);
            ((ObjectNode) model.at("/textGeneralPaneModel/textPaneModel")).put("text", "typed");
            ((ObjectNode) model.at("/textGeneralPaneModel/sizePositionPaneModel"))
               .put("height", 77).put("sizeFollowsDensity", false);
            ((ObjectNode) model.at("/textGeneralPaneModel/paddingPaneModel")).put("left", 9);
            write(service, name, model);
            append(out, title + " changed", xml(name));
         }
      }

      String record = System.getProperty("text.dialog.record");

      if(record != null) {
         Files.writeString(Path.of(record), out);
         return;
      }

      try(InputStream in = getClass().getResourceAsStream("text-dialog.txt")) {
         String[] expected = new String(in.readAllBytes(), StandardCharsets.UTF_8)
            .replace("\r", "").split("(?m)^### ");
         String[] found = out.toString().split("(?m)^### ");

         for(int i = 0; i < Math.min(expected.length, found.length); i++) {
            assertEquals(expected[i], found[i]);
         }

         assertEquals(49, expected.length);
         assertEquals(expected.length, found.length);
      }
   }

   private JsonNode read(TextPropertyDialogService service, String name) throws Exception {
      return mapper.valueToTree(
         service.getTextPropertyDialogModel(composer.getRuntimeId(), name, null));
   }

   private String withoutTables(JsonNode model) throws Exception {
      JsonNode copy = model.deepCopy();
      assertNotNull(((ObjectNode) copy.path("dataOutputPaneModel")).remove("targetTree"));
      // the properties of a class have no order of their own
      return sorted.writeValueAsString(sorted.treeToValue(copy, Object.class));
   }

   private void write(TextPropertyDialogService service, String name, JsonNode model)
      throws Exception
   {
      // as Apply, which sends none
      ((ObjectNode) model).remove("revision");
      service.setTextPropertyDialogModel(
         composer.getRuntimeId(), name, mapper.treeToValue(model, TextPropertyDialogModel.class),
         "", null, mock(CommandDispatcher.class));
   }

   // the action names are a set without an order of its own
   private String xml(String name) {
      return Pattern.compile("(?<=<actionNames><!\\[CDATA\\[)[^]]*")
         .matcher(TitleRunScriptFixture.xml(sheet.vs().getAssembly(name)))
         .replaceAll(names -> Matcher.quoteReplacement(
            Arrays.stream(names.group().split("\\^")).sorted().collect(Collectors.joining("^"))));
   }

   private void add(String name, String kind, VizMark mark) {
      TextVSAssembly text = new TextVSAssembly(sheet.vs(), name);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) text.getVSAssemblyInfo();
      info.setVizMark(mark);
      info.initDefaultFormat();
      info.setPixelOffset(new Point(10, 20));
      info.setPixelSize(new Dimension(150, 40));
      ScalarBindingInfo binding = new ScalarBindingInfo();
      binding.setTableName(sheet.chart().getTableName());
      binding.setColumnValue(sheet.chart().getVSChartInfo().getYField(0).getName());
      binding.setAggregateValue("Sum");

      switch(kind) {
      case "static" -> info.setTextValue("a\nb & <c>");
      case "parameter" -> info.setTextValue("$(p)");
      case "expression" -> info.setTextValue("='New ' + 1");
      case "bound" -> {
         info.setScalarBindingInfo(binding);
         info.setScript("var x = 1;");
         info.setScriptEnabled(true);
         info.getFormat().getUserDefinedFormat().setFormatValue(XConstants.DECIMAL_FORMAT);
      }
      case "weighted" -> {
         binding.setAggregateValue("WeightedAverage");
         binding.setColumn2Value(binding.getColumnValue());
         binding.setScale(1000);
         info.setScalarBindingInfo(binding);
      }
      case "dynamic column" -> {
         binding.setColumnValue("$(col)");
         binding.setAggregateValue("=agg");
         info.setScalarBindingInfo(binding);
      }
      case "auto size" -> info.setAutoSizeValue(true);
      case "url" -> {
         info.setTextValue("https://example.com");
         info.setUrlValue(true);
      }
      default -> fail(kind);
      }

      sheet.vs().addAssembly(text);
   }

   private static void append(StringBuilder out, String name, String content) {
      out.append("### ").append(name).append('\n')
         .append(content.replace("\r", "").strip()).append('\n');
   }

   @RegisterExtension
   RuntimeViewsheetExtension composer = TitleRunScriptFixture.open(false);

   private final TitleRunScriptFixture sheet = new TitleRunScriptFixture(composer);
   private final ObjectMapper mapper = new ObjectMapper();
   private final ObjectMapper sorted =
      new ObjectMapper().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

   @Autowired
   private ApplicationContext context;
}
