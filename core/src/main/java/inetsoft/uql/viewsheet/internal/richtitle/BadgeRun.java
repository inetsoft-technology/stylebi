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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A badge: a text value drawn in a pill, with an optional leading symbol. The inherited
 * foreground is the pill's text colour.
 */
public class BadgeRun extends TextRun {
   public BadgeRun(String id, String value) {
      super(id, value);
   }

   /**
    * @return the leading symbol, or null for none.
    */
   public SymbolShape getLeading() {
      return leading;
   }

   public void setLeading(SymbolShape leading) {
      this.leading = leading;
   }

   /**
    * @return the pill colour, or null for the default.
    */
   public RunColor getBackground() {
      return background;
   }

   public void setBackground(RunColor background) {
      this.background = background;
   }

   /**
    * @return the polarity that seeds the rules, or null for none.
    */
   public Polarity getPolarity() {
      return polarity;
   }

   public void setPolarity(Polarity polarity) {
      this.polarity = polarity;
   }

   public boolean isShowStateWord() {
      return showStateWord;
   }

   public void setShowStateWord(boolean showStateWord) {
      this.showStateWord = showStateWord;
   }

   /**
    * @return the driver of the leading symbol, or null to use the badge's.
    */
   public DynamicValue2 getLeadingDriver() {
      return leadingDriver;
   }

   /**
    * Sets the leading driver's design value; null or empty clears it.
    */
   public void setLeadingDriver(String value) {
      leadingDriver = value == null || value.isEmpty() ?
         null : new DynamicValue2(value, XSchema.STRING);
   }

   // the leading driver's design value, null when unset or empty
   private String leadingDriverValue() {
      String text = leadingDriver == null ? null : leadingDriver.getDValue();
      return text == null || text.isEmpty() ? null : text;
   }

   /**
    * @return the name of the matched rule when the state word is on, or null.
    */
   public String stateWord() {
      RunHighlight match = showStateWord ? getMatch() : null;
      return match == null ? null : match.getName();
   }

   @Override
   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> values = new ArrayList<>(super.getDynamicValues());

      if(leadingDriverValue() != null) {
         values.add(leadingDriver);
      }

      return values;
   }

   @Override
   public void resetRuntimeValues() {
      super.resetRuntimeValues();

      if(leadingDriver != null) {
         leadingDriver.setRValue(null);
      }
   }

   /**
    * @return the leading symbol to draw, AUTO resolved from the leading driver, else the
    * driver, or the value when there is neither; null without a leading symbol.
    */
   public SymbolShape leadingDirection() {
      if(leading == null) {
         return null;
      }

      DynamicValue2 source = leadingDriverValue() != null ? leadingDriver :
         hasDriver() ? getDriver() : getValue();
      return leading.resolve(source.getRuntimeValue(true));
   }

   /**
    * @return false; a badge is dropped whole, never kept as a value.
    */
   @Override
   public boolean isValueRun() {
      return false;
   }

   @Override
   public void setValueRun(boolean valueRun) {
   }

   /**
    * Ignored; a badge always shows its own value.
    */
   @Override
   public void setSource(String source) {
   }

   /**
    * @return false; a badge keeps its own automatic gap.
    */
   @Override
   public boolean isSpaceBefore() {
      return false;
   }

   @Override
   public void setSpaceBefore(boolean spaceBefore) {
   }

   @Override
   protected String getTagName() {
      return "badge";
   }

   @Override
   protected void writeKindAttributes(PrintWriter writer) {
      if(leading != null) {
         writer.print(" leading=\"" + leading.getName() + "\"");
      }

      if(background != null) {
         writer.print(" bg=\"" + background.toAttribute() + "\"");
      }

      if(polarity != null) {
         writer.print(" polarity=\"" + polarity.getName() + "\"");
      }

      if(showStateWord) {
         writer.print(" stateWord=\"true\"");
      }

      writeSigned(writer);
   }

   @Override
   protected boolean hasTrailingChildren() {
      return leadingDriverValue() != null || super.hasTrailingChildren();
   }

   @Override
   protected void writeTrailingChildren(PrintWriter writer) {
      if(leadingDriverValue() != null) {
         writer.print("<leadingDriver><![CDATA[" + Tool.cdataText(leadingDriverValue()) +
                      "]]></leadingDriver>");
      }

      super.writeTrailingChildren(writer);
   }

   @Override
   void parseXML(Element elem) throws Exception {
      super.parseXML(elem);
      setLeadingDriver(Tool.getChildValueByTagName(elem, "leadingDriver"));
      polarity = Polarity.of(Tool.getAttribute(elem, "polarity"));
      showStateWord = "true".equals(Tool.getAttribute(elem, "stateWord"));
      leading = SymbolShape.of(Tool.getAttribute(elem, "leading"), null);
      background = RunColor.parse(Tool.getAttribute(elem, "bg"));
   }

   @Override
   public BadgeRun clone() {
      BadgeRun copy = (BadgeRun) super.clone();
      copy.leadingDriver = leadingDriver == null ? null : (DynamicValue2) leadingDriver.clone();
      return copy;
   }

   @Override
   public boolean equals(Object obj) {
      if(!super.equals(obj)) {
         return false;
      }

      BadgeRun run = (BadgeRun) obj;
      return leading == run.leading && Objects.equals(background, run.background) &&
         polarity == run.polarity && showStateWord == run.showStateWord &&
         Objects.equals(leadingDriverValue(), run.leadingDriverValue());
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), leading, background, polarity, showStateWord,
                          leadingDriverValue());
   }

   @Override
   String getNamePrefix() {
      return "badge";
   }

   @Override
   void applyScript(TitleProperty prop, Object value) {
      super.applyScript(prop, value);

      switch(prop) {
      case COLOR:
         // a tone is an ink and fill pair, a fixed colour only the ink
         if(((RunColor) value).getTone() != null) {
            setBackground((RunColor) value);
         }

         break;
      case POLARITY:
         applyPolarity(value == RichTitle.NO_POLARITY ? null : (Polarity) value);
         break;
      case SHOW_STATE_WORD:
         setShowStateWord((Boolean) value);
         break;
      default:
         break;
      }
   }

   // swaps the seeded rules, or adds them when there are none; edited rules stay
   private void applyPolarity(Polarity next) {
      RunHighlightGroup group = getHighlightGroup();
      boolean seeded = polarity != null && polarity.isSeeded(group);

      if(seeded || group == null || !group.hasRules()) {
         setHighlightGroup(next == null ? null : next.seededRules());
      }

      polarity = next;
   }

   private SymbolShape leading;
   private RunColor background;
   private Polarity polarity;
   private boolean showStateWord;
   private DynamicValue2 leadingDriver;
}
