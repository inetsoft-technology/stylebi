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
package inetsoft.report.composition.graph;

import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.aesthetic.CategoricalColorFrameContext;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83611: a pin keyed by the label the legend shows ("FY2025") must survive the colour sync
 * that runs before the legend spec receives the user field format; otherwise the sync stores a
 * palette colour under the raw key, which then wins over the label pin at render time.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class
)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSFrameVisitorLabelKeyPinTest {
   private static Date year(int y) {
      Calendar cal = Calendar.getInstance();
      cal.clear();
      cal.set(y, Calendar.JANUARY, 1);
      return cal.getTime();
   }

   private DataSet data() {
      return new DefaultDataSet(new Object[][] {
         { "Year" }, { year(2023) }, { year(2024) }, { year(2025) }, { year(2026) }
      });
   }

   private CategoricalColorFrame pinnedFrame(boolean labelFormatKnown) {
      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.setField("Year");
      frame.getLegendSpec().getTextSpec().setFormat(new SimpleDateFormat("yyyy"));
      frame.setKeyFormat(new SimpleDateFormat("yyyy"));

      if(labelFormatKnown) {
         frame.setLabelFormat(new SimpleDateFormat("'FY'yyyy"));
      }

      frame.setColor("2024", Color.RED);
      frame.setColor("FY2025", Color.BLACK);
      frame.init(data());
      return frame;
   }

   private void sync(CategoricalColorFrame frame) {
      try(CategoricalColorFrameContext.Scope scope = CategoricalColorFrameContext.bind(null)) {
         VSFrameVisitor.syncCategoricalFrame(frame, data());
      }
   }

   @Test
   void aLabelKeyedPinIsStillDrawnAfterTheSyncAndTheUserFormatArrives() {
      CategoricalColorFrame frame = pinnedFrame(true);
      sync(frame);
      // the graph generator gives the legend the user format after the sync
      frame.getLegendSpec().getTextSpec().setFormat(new SimpleDateFormat("'FY'yyyy"));

      assertEquals(Color.BLACK, frame.getColor(year(2025)));
      assertEquals(Color.RED, frame.getColor(year(2024)));
      assertNotEquals(Color.BLACK, frame.getColor(year(2026)));
   }

   @Test
   void withoutTheLabelFormatTheSyncOverridesTheLabelPin() {
      // documents why the label format has to be known before the sync
      CategoricalColorFrame frame = pinnedFrame(false);
      sync(frame);
      frame.getLegendSpec().getTextSpec().setFormat(new SimpleDateFormat("'FY'yyyy"));

      assertNotEquals(Color.BLACK, frame.getColor(year(2025)));
   }
}
