package inetsoft.graph.aesthetic;

import inetsoft.graph.internal.OKLab;

import java.awt.Color;
import java.util.Arrays;
import java.util.Collections;

/**
 * Derives the house ramps' stops from each ramp's fixed source hues below, keeping hue and relative
 * chroma while remapping lightness onto a band that clears both chart surfaces. Lives in test
 * sources because nothing derives a ramp at runtime - the three house ramps are fixed, authored
 * literally, and this class exists to prove the authored hexes are still what the rule produces.
 */
public final class ChartRampDerivation {
   public enum Kind { SEQUENTIAL, DIVERGING }

   public static final Color LIGHT_SURFACE = new Color(0xF8F7F4);
   public static final Color DARK_SURFACE = new Color(0x252428);

   /** The dark card a chart paints on, VSObjectChromeDefaults.cardComposite. */
   public static final Color DARK_CARD = new Color(0x313034);
   /**
    * How far a dark ramp's lowest stop sits above the dark card in OKLab lightness. More than the
    * clearance of DELTA_L_MIN, so that the lowest region of a map differs from the no-data land and
    * a brushed low value recedes instead of brightening.
    */
   public static final double DARK_DELTA_L = 0.20;

   /** Every stop clears both surfaces by at least this much OKLab lightness. */
   public static final double DELTA_L_MIN = 0.12;
   /** Chroma probe: large enough that toColorInGamut always bisects down to the ceiling. */
   public static final double CHROMA_PROBE = 0.40;
   /** How much of the available chroma ceiling a fully-saturated stop takes. */
   public static final double CHROMA_FILL = 0.90;
   /** Inset from the C1 boundary, so 8-bit quantization cannot round a stop across it. */
   public static final double EPSILON = 0.01;

   public static final String[] AMBER_SOURCE = {
      "FCEFE0", "F7DDBB", "EFBE87", "DE9A4A", "C1731A", "96520B", "5E3204"
   };
   public static final String[] TEAL_SOURCE = {
      "E2F4F2", "BCE6E1", "7FCEC7", "35AFA6", "1D8A86", "12665F", "0A3F3B"
   };
   public static final String[] VARIANCE_SOURCE = {
      "12665F", "35AFA6", "A8D8D3", "EFEDE7", "F2C89A", "DE9A4A", "96520B"
   };

   private ChartRampDerivation() {
   }

   /** The low end of the usable lightness band: dark surface plus the clearance. */
   public static double bandLow() {
      return lightnessOf(DARK_SURFACE) + DELTA_L_MIN;
   }

   /** The high end of the usable lightness band: light surface minus the clearance. */
   public static double bandHigh() {
      return lightnessOf(LIGHT_SURFACE) - DELTA_L_MIN;
   }

   public static double lightnessOf(Color c) {
      return OKLab.fromColor(c)[0];
   }

   /**
    * The rule.
    *
    * Sequential: keep each source stop's hue, remap its lightness linearly from the source range
    * onto the usable band, and give it the same relative share of the chroma available at its new
    * lightness. The near-white low end therefore becomes a light but chromatic colour instead of a
    * tint of the canvas.
    *
    * Diverging: hold lightness flat at the band's midpoint so lightness carries no signal, keep the
    * wings' hues, and run chroma from zero at the centre to the ceiling at each end. "At target"
    * becomes an achromatic mark rather than an absent one.
    */
   public static String[] derive(String[] sourceHex, Kind kind) {
      double[][] lch = toLCH(sourceHex);
      return kind == Kind.SEQUENTIAL ?
         deriveSequential(lch, bandLow() + EPSILON, bandHigh() - EPSILON) : deriveDiverging(lch);
   }

   /**
    * The rule for a sequential ramp on a dark chart, dim to bright: the sequential rule, reading
    * the source from its dark end, on a band from DARK_DELTA_L above the dark card to the same high
    * end. The brightest stop is therefore the palest stop of the light table.
    */
   public static String[] deriveDark(String[] sourceHex) {
      double[][] lch = toLCH(sourceHex);
      Collections.reverse(Arrays.asList(lch));
      return deriveSequential(lch, lightnessOf(DARK_CARD) + DARK_DELTA_L, bandHigh() - EPSILON);
   }

   private static double[][] toLCH(String[] sourceHex) {
      double[][] lch = new double[sourceHex.length][];

      for(int i = 0; i < sourceHex.length; i++) {
         lch[i] = OKLab.toLCH(OKLab.fromColor(Color.decode("#" + sourceHex[i])));
      }

      return lch;
   }

   private static String[] deriveSequential(double[][] lch, double low, double high) {
      double srcLo = Double.MAX_VALUE;
      double srcHi = -Double.MAX_VALUE;
      double srcCMax = 0;

      for(double[] stop : lch) {
         srcLo = Math.min(srcLo, stop[0]);
         srcHi = Math.max(srcHi, stop[0]);
         srcCMax = Math.max(srcCMax, stop[1]);
      }

      String[] out = new String[lch.length];

      for(int i = 0; i < lch.length; i++) {
         double t = (lch[i][0] - srcLo) / (srcHi - srcLo);
         double l = low + t * (high - low);
         double hue = lch[i][2];
         double share = srcCMax == 0 ? 0 : lch[i][1] / srcCMax;

         out[i] = hex(OKLab.toColorInGamut(l, share * chromaCeiling(l, hue) * CHROMA_FILL, hue));
      }

      return out;
   }

   private static String[] deriveDiverging(double[][] lch) {
      int mid = lch.length / 2;
      // EPSILON cancels in the average; written symmetrically so the band's definition stays in
      // one shape across both derivations
      double l = ((bandLow() + EPSILON) + (bandHigh() - EPSILON)) / 2;
      String[] out = new String[lch.length];

      for(int i = 0; i < lch.length; i++) {
         if(i == mid) {
            out[i] = hex(OKLab.toColorInGamut(l, 0, 0));
            continue;
         }

         double hue = lch[i][2];
         double share = Math.abs(i - mid) / (double) mid;

         out[i] = hex(OKLab.toColorInGamut(l, share * chromaCeiling(l, hue) * CHROMA_FILL, hue));
      }

      return out;
   }

   /** The most chroma sRGB can hold at this lightness and hue. */
   public static double chromaCeiling(double l, double hue) {
      Color capped = OKLab.toColorInGamut(l, CHROMA_PROBE, hue);
      return OKLab.toLCH(OKLab.fromColor(capped))[1];
   }

   public static String hex(Color c) {
      return String.format("%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
   }

   /** The seven stops joined as AbstractSplineColorFrame.getColorRamps() expects them. */
   public static String joined(String[] stops) {
      return String.join("", stops);
   }
}
