package inetsoft.graph.aesthetic;

import inetsoft.graph.rgb.AbstractSplineColorFrame;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import java.io.*;

import static inetsoft.graph.aesthetic.ChartRampDerivation.*;
import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class HouseRampTest {
   @Test
   void authoredStopsAgreeWithTheDerivationRule() throws Exception {
      assertEquals(joined(derive(AMBER_SOURCE, Kind.SEQUENTIAL)), rampOf(AmberColorFrame.class));
      assertEquals(joined(derive(TEAL_SOURCE, Kind.SEQUENTIAL)), rampOf(TealColorFrame.class));
      assertEquals(joined(derive(VARIANCE_SOURCE, Kind.DIVERGING)), rampOf(VarianceColorFrame.class));
   }

   @Test
   void eachRampDeclaresExactlySevenStops() throws Exception {
      for(String ramp : new String[] { rampOf(AmberColorFrame.class),
                                       rampOf(TealColorFrame.class),
                                       rampOf(VarianceColorFrame.class) })
      {
         assertEquals(42, ramp.length(), "seven six-digit stops");
      }
   }

   @Test
   void darkStopsAgreeWithTheDarkRule() {
      assertEquals(joined(deriveDark(AMBER_SOURCE)), new AmberColorFrame().getDarkRamp());
      assertEquals(joined(deriveDark(TEAL_SOURCE)), new TealColorFrame().getDarkRamp());
      assertEquals(42, new AmberColorFrame().getDarkRamp().length(), "seven six-digit stops");
      assertEquals(42, new TealColorFrame().getDarkRamp().length(), "seven six-digit stops");
   }

   // even a frame switched to the dark stops is stored as the plain ramp
   @Test
   void theDarkStopsAreNeverStored() throws Exception {
      for(HouseSequentialColorFrame dark : new HouseSequentialColorFrame[] {
         new AmberColorFrame(), new TealColorFrame() })
      {
         String light = xml(VisualFrameWrapper.wrap((VisualFrame) dark.clone()));
         dark.setDark(true);
         VisualFrameWrapper wrapper = VisualFrameWrapper.wrap(dark);
         assertEquals(light, xml(wrapper));

         Document doc = Tool.parseXML(new StringReader(xml(wrapper)));
         VisualFrame parsed =
            VisualFrameWrapper.createVisualFrame(doc.getDocumentElement()).getVisualFrame();
         assertSame(dark.getClass(), parsed.getClass());
         assertFalse(((HouseSequentialColorFrame) parsed).isDark());
      }
   }

   private static String xml(VisualFrameWrapper wrapper) {
      StringWriter buf = new StringWriter();
      wrapper.writeXML(new PrintWriter(buf));
      return buf.toString();
   }

   /**
    * Guards cross-wiring: a case label that resolves to the wrong wrapper class. It does not catch
    * a case label that fails to match at all - createWrapper's switch is a fast path and its
    * Class.forName default recovers the same wrapper by name, so a misspelled label costs a
    * reflective load and nothing else.
    */
   @Test
   void eachFrameSurvivesTheWrapperRoundTrip() throws Exception {
      assertRoundTrips(new AmberColorFrame(), AmberColorFrameWrapper.class);
      assertRoundTrips(new TealColorFrame(), TealColorFrameWrapper.class);
      assertRoundTrips(new VarianceColorFrame(), VarianceColorFrameWrapper.class);
   }

   private void assertRoundTrips(LinearColorFrame frame, Class<?> expected) throws Exception {
      VisualFrameWrapper wrapper = VisualFrameWrapper.wrap(frame);
      assertSame(expected, wrapper.getClass(), "wrap() must resolve the declared switch case");

      StringWriter buf = new StringWriter();
      wrapper.writeXML(new PrintWriter(buf));

      Document doc = Tool.parseXML(new StringReader(buf.toString()));
      VisualFrameWrapper parsed = VisualFrameWrapper.createVisualFrame(doc.getDocumentElement());

      assertSame(expected, parsed.getClass(), "parse must resolve the same wrapper");
      assertEquals(frame.getClass(), parsed.getVisualFrame().getClass());
   }

   /**
    * getColorRamps() is protected, and the house frames live in a different package from this test's
    * AbstractSplineColorFrame, so read the table reflectively rather than widening production access
    * for a test.
    */
   private static String rampOf(Class<? extends AbstractSplineColorFrame> cls) throws Exception {
      java.lang.reflect.Method m =
         AbstractSplineColorFrame.class.getDeclaredMethod("getColorRamps");
      m.setAccessible(true);

      String[] ramps = (String[]) m.invoke(cls.getDeclaredConstructor().newInstance());
      assertEquals(1, ramps.length, "a house ramp declares exactly one stop table");

      return ramps[0];
   }
}
