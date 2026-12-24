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
package inetsoft.graph.aesthetic;

import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.scale.LinearScale;
import inetsoft.graph.scale.LogScale;
import inetsoft.graph.scale.Scale;
import inetsoft.graph.visual.ElementVO;
import inetsoft.report.composition.graph.BrushDataSet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A Teal that draws the diverging ramp, centred on zero, when its data crosses zero.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class AutoDivergingColorFrameTest {
   private static final String FIELD = "Sum(V)";

   private static DataSet data(double... values) {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { FIELD };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      return new DefaultDataSet(rows);
   }

   private static AutoDivergingColorFrame frame(DataSet data) {
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.init(data);
      return frame;
   }

   @Test
   void staysTealWhenTheRangeIsPositive() {
      AutoDivergingColorFrame frame = frame(data(1, 2, 3, 4, 5));
      assertFalse(frame.isDiverging());
      assertEquals(new TealColorFrame().getColor(0.5), frame.getColor(0.5));
   }

   @Test
   void touchingZeroStaysTeal() {
      assertFalse(frame(data(0, 1, 3, 5)).isDiverging());
   }

   @Test
   void crossingZeroDrawsVarianceCentredOnZero() {
      AutoDivergingColorFrame frame = frame(data(-2, 6));
      VarianceColorFrame variance = new VarianceColorFrame();
      assertTrue(frame.isDiverging());
      assertEquals(-frame.getScale().getMax(), frame.getScale().getMin());
      assertEquals(variance.getColor(0.5), frame.getColor((Object) 0.0));
      assertEquals(variance.getColor(1.0), frame.getColor((Object) frame.getScale().getMax()));
   }

   @Test
   void aRebuiltScaleIsCentredAgain() {
      DataSet data = data(-2, 6);
      AutoDivergingColorFrame frame = frame(data);
      frame.setScaleOption(frame.getScaleOption() | Scale.ZERO);
      frame.setScale(null);
      frame.init(data);
      assertTrue(frame.isDiverging());
      assertEquals(-frame.getScale().getMax(), frame.getScale().getMin());
   }

   @Test
   void aReversedScaleIsCentred() {
      DataSet data = data(-2, 6);
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      LinearScale scale = new LinearScale();
      scale.setReversed(true);
      scale.setFields(FIELD);
      teal.setScale(scale);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.init(data);
      assertTrue(frame.isDiverging());
      assertEquals(-frame.getScale().getMax(), frame.getScale().getMin());

      // reversed: the largest value takes the ramp's low end
      double m = Math.abs(frame.getScale().getMax());
      VarianceColorFrame variance = new VarianceColorFrame();
      assertEquals(variance.getColor(0.0), frame.getColor((Object) m));
      assertEquals(variance.getColor(0.5), frame.getColor((Object) 0.0));
      assertEquals(variance.getColor(1.0), frame.getColor((Object) (-m)));
      assertTrue(frame.getScale().getMin() > frame.getScale().getMax(),
                 "a reversed scale runs from +M down to -M");
   }

   // a Teal whose scale carries an author's min and/or max, as a script leaves it
   private static AutoDivergingColorFrame authorFrame(Number min, Number max, boolean reversed) {
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      LinearScale scale = new LinearScale(FIELD);

      if(min != null) {
         scale.setMin(min);
      }

      if(max != null) {
         scale.setMax(max);
      }

      // reversed after the bounds, so they stay the low and high values
      scale.setReversed(reversed);
      teal.setScale(scale);
      return AutoDivergingColorFrame.from(teal);
   }

   @Test
   void anAuthorsMinAndMaxAreKept() {
      AutoDivergingColorFrame frame = authorFrame(-1, 4, false);
      frame.init(data(-2, 6));
      assertTrue(frame.isDiverging());
      assertEquals(-1, frame.getScale().getMin());
      assertEquals(4, frame.getScale().getMax());
      assertEquals(new VarianceColorFrame().getColor(0.0), frame.getColor((Object) (-1.0)));
      assertEquals(new VarianceColorFrame().getColor(1.0), frame.getColor((Object) 4.0));
   }

   @Test
   void anAuthorsReversedBoundsAreKept() {
      AutoDivergingColorFrame frame = authorFrame(-1, 4, true);
      frame.init(data(-2, 6));
      assertTrue(frame.isDiverging());
      // reversed: the min runs from the larger bound
      assertEquals(4, frame.getScale().getMin());
      assertEquals(-1, frame.getScale().getMax());
   }

   @Test
   void anAuthorsRangeFromZeroStaysTeal() {
      AutoDivergingColorFrame frame = authorFrame(0, null, false);
      frame.setSignData(data(-2, 6));
      frame.init(data(-2, 6));
      assertFalse(frame.isDiverging());
      assertEquals(0, frame.getScale().getMin());
      assertTrue(frame.getScale().getMax() >= 6, "premise: the open side covers the data");
      assertEquals(new TealColorFrame().getColor(0.5), frame.getColor(0.5));
   }

   @Test
   void anAuthorsRangeUpToZeroStaysTeal() {
      AutoDivergingColorFrame frame = authorFrame(-5, 0, false);
      frame.setSignData(data(-6, 2));
      frame.init(data(-6, 2));
      assertFalse(frame.isDiverging());
      assertEquals(-5, frame.getScale().getMin());
      assertEquals(0, frame.getScale().getMax());
   }

   // a chart script sets a bound on the drawn frame's scale, then the plotter inits the frame again
   private static AutoDivergingColorFrame reinit(DataSet data, Number min, Number max) {
      AutoDivergingColorFrame frame = frame(data);
      assertTrue(frame.isDiverging(), "premise: the first init diverges");
      LinearScale scale = (LinearScale) frame.getScale();

      if(min != null) {
         scale.setMin(min);
      }

      if(max != null) {
         scale.setMax(max);
      }

      frame.init(data);
      return frame;
   }

   @Test
   void aMinSetAfterInitIsKept() {
      AutoDivergingColorFrame frame = reinit(data(-2, 6), -1, null);
      assertTrue(frame.isDiverging());
      assertEquals(-1, frame.getScale().getMin());
      assertEquals(6, frame.getScale().getMax());
   }

   @Test
   void aMaxSetAfterInitIsKept() {
      AutoDivergingColorFrame frame = reinit(data(-6, 2), null, 4);
      assertTrue(frame.isDiverging());
      assertEquals(-6, frame.getScale().getMin());
      assertEquals(4, frame.getScale().getMax());
   }

   @Test
   void aLargerMaxSetAfterInitWidensTheOpenMin() {
      // the -6 the first init set is the frame's, not the author's
      AutoDivergingColorFrame frame = reinit(data(-2, 6), null, 10);
      assertTrue(frame.isDiverging());
      assertEquals(-10, frame.getScale().getMin());
      assertEquals(10, frame.getScale().getMax());
   }

   @Test
   void aMinOfZeroSetAfterInitStaysTeal() {
      AutoDivergingColorFrame frame = reinit(data(-2, 6), 0, null);
      assertFalse(frame.isDiverging());
      assertEquals(0, frame.getScale().getMin());
   }

   @Test
   void aReinitWithoutAnAuthorBoundStaysCentred() {
      AutoDivergingColorFrame frame = reinit(data(-2, 6), null, null);
      assertTrue(frame.isDiverging());
      assertEquals(-6, frame.getScale().getMin());
      assertEquals(6, frame.getScale().getMax());
   }

   @Test
   void aLogScaleNeverDiverges() {
      DataSet data = data(-2, 6);
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      LogScale scale = new LogScale();
      scale.setFields(FIELD);
      teal.setScale(scale);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.init(data);
      assertFalse(frame.isDiverging());
   }

   @Test
   void theAllDataColumnDecides() {
      BrushDataSet data = brush(false);
      assertTrue(data.indexOfHeader(ElementVO.ALL_PREFIX + FIELD) >= 0,
                 "premise: the brushed data carries the all-data column");

      AutoDivergingColorFrame frame = frame(data);
      assertTrue(frame.isDiverging());
      assertEquals(-3, frame.getScale().getMin());
      assertEquals(3, frame.getScale().getMax());
   }

   @Test
   void aBrushedOnlySetDecidesOnItsSignData() {
      BrushDataSet data = brush(true);
      assertNull(data.getData(ElementVO.ALL_PREFIX + FIELD, 0),
                 "premise: brushed rows only, so the all-data column holds no value");

      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.setSignData(states(-2, 1, 3));
      frame.init(data);

      // decided on all data, centred on the brushed range
      assertTrue(frame.isDiverging());
      assertEquals(-3, frame.getScale().getMin());
      assertEquals(3, frame.getScale().getMax());
   }

   @Test
   void signDataDecidesOverThePlottedData() {
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.setSignData(data(-2, 6));
      frame.init(data(1, 5));

      assertTrue(frame.isDiverging());
      assertEquals(-5, frame.getScale().getMin());
      assertEquals(5, frame.getScale().getMax());
   }

   @Test
   void signDataWithoutTheFieldIsIgnored() {
      DataSet other = new DefaultDataSet(new Object[][] { { "Other" }, { -2.0 }, { 6.0 } });

      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      AutoDivergingColorFrame positive = AutoDivergingColorFrame.from(teal);
      positive.setSignData(other);
      positive.init(data(1, 5));
      assertFalse(positive.isDiverging());

      AutoDivergingColorFrame crossing = AutoDivergingColorFrame.from(teal);
      crossing.setSignData(other);
      crossing.init(data(-2, 6));
      assertTrue(crossing.isDiverging());
   }

   @Test
   void signDataIsNotPartOfEquality() {
      AutoDivergingColorFrame a = frame(data(1, 5));
      AutoDivergingColorFrame b = frame(data(1, 5));
      b.setSignData(data(1, 5));
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
   }

   // all data CA -2, NY 1, TX 3; brushed NY 1, TX 3
   private static BrushDataSet brush(boolean brushedOnly) {
      BrushDataSet data = new BrushDataSet(states(-2, 1, 3), states(1, 3));
      data.setBrushedDataOnly(brushedOnly);
      return data;
   }

   private static DataSet states(double... values) {
      String[] all = { "CA", "NY", "TX" };
      String[] names = values.length == all.length ? all : new String[] { "NY", "TX" };
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "State", FIELD };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { names[i], values[i] };
      }

      return new DefaultDataSet(rows);
   }

   @Test
   void aLaterPositiveRangeReturnsToTeal() {
      AutoDivergingColorFrame frame = frame(data(-2, 6));
      assertTrue(frame.isDiverging());

      frame.setScale(null);
      frame.init(data(1, 5));
      assertFalse(frame.isDiverging());
      assertEquals(new TealColorFrame().getColor(0.3), frame.getColor(0.3));
   }

   @Test
   void lowStopRemapsOnlyTeal() {
      AutoDivergingColorFrame positive = frame(data(1, 5));
      positive.setLowStop(0.25);
      assertEquals(new TealColorFrame().getColor(0.25), positive.getColor(0.0));

      AutoDivergingColorFrame crossing = frame(data(-2, 6));
      crossing.setLowStop(0.25);
      assertEquals(new VarianceColorFrame().getColor(0.5), crossing.getColor(0.5));
   }

   @Test
   void fromCopiesTheTealsSettings() {
      TealColorFrame teal = new TealColorFrame();
      teal.setField(FIELD);
      teal.setScaleOption(Scale.ZERO);
      teal.getLegendSpec().setVisible(false);
      LinearScale scale = new LinearScale(FIELD);
      teal.setScale(scale);

      AutoDivergingColorFrame copy = AutoDivergingColorFrame.from(teal);
      assertEquals(FIELD, copy.getField());
      assertEquals(Scale.ZERO, copy.getScaleOption());
      assertFalse(copy.getLegendSpec().isVisible());
      assertNotNull(copy.getScale());
      assertEquals(0, copy.getLowStop());
   }

   @Test
   void equalsSeesDivergingAndLowStop() {
      AutoDivergingColorFrame a = frame(data(1, 5));
      AutoDivergingColorFrame b = frame(data(1, 5));
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());

      b.setLowStop(0.25);
      assertNotEquals(a, b);

      assertNotEquals(a, frame(data(-2, 6)));
   }

   @Test
   void aCloneKeepsItsState() {
      AutoDivergingColorFrame frame = frame(data(-2, 6));
      frame.setLowStop(0.25);
      DataSet sign = data(-2, 6);
      frame.setSignData(sign);
      AutoDivergingColorFrame copy = (AutoDivergingColorFrame) frame.clone();
      assertTrue(copy.isDiverging());
      assertEquals(0.25, copy.getLowStop());
      assertSame(sign, copy.getSignData());
      assertEquals(frame, copy);
      assertEquals(frame.getColor((Object) 1.0), copy.getColor((Object) 1.0));
   }

   private static AutoDivergingColorFrame darkFrame(DataSet data) {
      TealColorFrame teal = darkTeal();
      teal.setField(FIELD);
      AutoDivergingColorFrame frame = AutoDivergingColorFrame.from(teal);
      frame.init(data);
      return frame;
   }

   private static TealColorFrame darkTeal() {
      TealColorFrame teal = new TealColorFrame();
      teal.setDark(true);
      return teal;
   }

   @Test
   void aDarkFrameDrawsTheDarkTeal() {
      AutoDivergingColorFrame frame = darkFrame(data(1, 5));
      assertTrue(frame.isDark());
      assertFalse(frame.isDiverging());

      for(double t : new double[] { 0, 0.5, 1 }) {
         assertEquals(darkTeal().getColor(t), frame.getColor(t));
         assertNotEquals(new TealColorFrame().getColor(t), frame.getColor(t));
      }

      frame.setLowStop(0.25);
      assertEquals(darkTeal().getColor(0.25), frame.getColor(0.0));
   }

   @Test
   void aDarkFrameDivergesToTheSameVariance() {
      AutoDivergingColorFrame frame = darkFrame(data(-2, 6));
      assertTrue(frame.isDiverging());

      for(double t : new double[] { 0, 0.5, 1 }) {
         assertEquals(new VarianceColorFrame().getColor(t), frame.getColor(t));
      }

      // a later positive range returns to the dark stops
      frame.setScale(null);
      frame.init(data(1, 5));
      assertEquals(darkTeal().getColor(0.3), frame.getColor(0.3));
   }

   @Test
   void copiesOfADarkFrameStayDark() throws Exception {
      AutoDivergingColorFrame frame = darkFrame(data(1, 5));
      AutoDivergingColorFrame copy = (AutoDivergingColorFrame) frame.clone();
      assertTrue(copy.isDark());
      assertEquals(frame, copy);
      assertEquals(frame.getColor(0.2), copy.getColor(0.2));
      assertNotEquals(frame, frame(data(1, 5)), "a light and a dark frame draw differently");

      ByteArrayOutputStream buf = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(buf)) {
         out.writeObject(darkTeal());
      }

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(buf.toByteArray())))
      {
         TealColorFrame read = (TealColorFrame) in.readObject();
         assertTrue(read.isDark());
         assertEquals(darkTeal().getColor(0.2), read.getColor(0.2));
      }
   }

   @Test
   void switchingACloneLeavesTheOriginalAlone() {
      TealColorFrame stored = new TealColorFrame();
      TealColorFrame clone = (TealColorFrame) stored.clone();
      clone.setDark(true);
      assertFalse(stored.isDark());
      assertEquals(new TealColorFrame().getColor(0.0), stored.getColor(0.0));
      assertEquals(darkTeal().getColor(0.0), clone.getColor(0.0));

      clone.setDark(false);
      assertEquals(stored.getColor(0.0), clone.getColor(0.0));
   }
}
