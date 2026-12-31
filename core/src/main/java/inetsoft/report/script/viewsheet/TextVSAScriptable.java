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
package inetsoft.report.script.viewsheet;

import inetsoft.report.Presenter;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.report.internal.table.PresenterRef;
import inetsoft.report.internal.table.TableFormat;
import inetsoft.report.script.PropertyDescriptor;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.OutputVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.PopVSAssemblyInfo.PopLocation;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.TitleProperty;
import inetsoft.util.script.JavaScriptEngine;
import inetsoft.util.script.graal.ScriptFunction;
import inetsoft.util.script.graal.ScriptScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.beans.BeanInfo;
import java.beans.Introspector;
import java.lang.reflect.Method;
import java.util.*;

/**
 * The text viewsheet assembly scriptable in viewsheet scope.
 *
 * @version 10.3
 * @author InetSoft Technology Corp
 */
public class TextVSAScriptable extends OutputVSAScriptable {
   /**
    * Create a text viewsheet assembly scriptable.
    * @param box the specified viewsheet sandbox.
    */
   public TextVSAScriptable(ViewsheetSandbox box) {
      super(box);
   }

   /**
    * Get the name of the set of objects implemented by this Java class.
    */
   @Override
   public String getClassName() {
      return "TextVSA";
   }

   /**
    * Add assembly properties.
    */
   @Override
   protected void addProperties() {
      super.addProperties();

      OutputVSAssemblyInfo info = (OutputVSAssemblyInfo) getVSAssemblyInfo();

      addProperty("highlighted", new OutputHighlightedArray(info));

      addProperty("text", "getText", "setText", String.class,
                  info.getClass(), info);
      addProperty("wrapping", "isWrapping", "setWrapping", boolean.class,
                  getClass(), this);
      addProperty("autoSize", "isAutoSize", "setAutoSize", boolean.class,
                  info.getClass(), info);
      addProperty("scaleVertical", "isScaleVertical", "setScaleVertical", boolean.class,
                  info.getClass(), info);
      addProperty("embedAsURL", "isUrl", "setUrl", boolean.class,
                  info.getClass(), info);
      addProperty("popComponent", "getPopComponent", "setPopComponent",
                  String.class, getClass(), this);
      addProperty("popLocation", "getPopLocation", "setPopLocation",
                  String.class, getClass(), this);
      addProperty("popAlpha", "getAlpha", "setAlpha", String.class,
                  info.getClass(), info);

      try {
         addFunctionProperty(getClass(), "setPresenter", Object.class);
      }
      catch(Exception ex) {
         LOG.warn("Failed to register the text setPresenter function", ex);
      }
   }

   /**
    * Get a named property. A text is turned into a card and back while its scriptable lives, so
    * the members only a card has are not registered with the others.
    */
   @Override
   public Object getMember(String name) {
      if(isCardText(name)) {
         return getText();
      }

      if(!isCardMember(name)) {
         return super.getMember(name);
      }

      return ALT_TEXT.equals(name) ? getTitleAltText() : cardMembers.get(name);
   }

   @Override
   public boolean hasMember(String name) {
      return isCardMember(name) || super.hasMember(name);
   }

   @Override
   public void putMember(String name, Object value) {
      if(isCardText(name)) {
         Object text = JavaScriptEngine.unwrap(value);

         // a script's own variable of that name is hidden by the card's object
         if(text instanceof KpiCardScriptable || text instanceof KpiCardFieldScriptable) {
            LOG.warn("The script writes the object {} of a KPI card into the text of {}. " +
                     "Use one of its values, or another name for a variable of the script.",
                     text instanceof KpiCardScriptable ? KpiCardNames.CARD : KpiCardNames.FIELD,
                     getAssembly());
         }

         // a number is written as 5, not as 5.0
         setText((String) PropertyDescriptor.convert(
            value instanceof Number ? RichTitleValues.text(value) : value, String.class));
      }
      else if(!isCardMember(name)) {
         super.putMember(name, value);

         if("value".equals(name) && isCard()) {
            showValue(JavaScriptEngine.unwrap(value));
         }
      }
      else if(ALT_TEXT.equals(name)) {
         setTitleAltText(JavaScriptEngine.unwrap(value));
      }
      else {
         LOG.debug("{} ignores a write to {}", getAssembly(), name);
      }
   }

   @Override
   public Object[] getMemberKeys() {
      Object[] keys = super.getMemberKeys();

      if(!isCard()) {
         return keys;
      }

      Set<Object> ids = new LinkedHashSet<>(Arrays.asList(keys));
      ids.addAll(cardMembers.keySet());
      ids.add(ALT_TEXT);
      return ids.toArray();
   }

   @Override
   public String getSuffix(Object prop) {
      if(!isCardMember(String.valueOf(prop))) {
         return super.getSuffix(prop);
      }

      return KpiCardNames.FIELD.equals(prop) ? "[]" :
         cardMembers.get(prop) instanceof ScriptFunction ? "()" : "";
   }

   private boolean isCardMember(String name) {
      return name != null && (cardMembers.containsKey(name) || ALT_TEXT.equals(name)) && isCard();
   }

   // the text of a normal text is that of the info it was registered with, also in an export
   private boolean isCardText(String name) {
      return "text".equals(name) && isCard();
   }

   private boolean isCard() {
      return getVSAssemblyInfo() instanceof TextVSAssemblyInfo info && info.isCard();
   }

   /**
    * Get the script object of a piece of the card.
    * @param name the name of the piece.
    * @return the piece, or null when no piece has the name.
    */
   public ScriptScope titleRun(Object name) {
      return titleHost.titleRun(name);
   }

   /**
    * Get the script object of a cell of the card.
    * @param row the row the cell starts in, from 0.
    * @param col the column the cell starts in, from 0.
    * @return the cell, or null when none starts there.
    */
   public ScriptScope titleCell(Object row, Object col) {
      return titleHost.titleCell(row, col);
   }

   /**
    * Get what a screen reader says for the card.
    */
   public Object getTitleAltText() {
      return titleHost.getAltText();
   }

   /**
    * Set what a screen reader says for the card; null goes back to the design.
    */
   public void setTitleAltText(Object value) {
      titleHost.setAltText(value);
   }

   // the text of a card, one line per row of its pieces, as the running script reads it
   private String getText() {
      TextVSAssemblyInfo info = getInfo();
      return info.getRichTitle() == null ? null : info.scriptView().getText();
   }

   // the text of a card's value; null goes back to the value itself
   private void setText(String text) {
      TextVSAssemblyInfo info = getInfo();
      info.setText(text);

      // shown as it is written, as on a normal text; the format would turn '1234' into $1,234.00
      if(info.getRichTitle() != null) {
         info.getRichTitle().overrideRun(
            KpiCardNames.VALUE_RUN, TitleProperty.FORMAT, text == null ? RichTitle.INHERIT :
            new XFormatInfo(TableFormat.MESSAGE_FORMAT, "{0}"));
      }
   }

   /**
    * Show the value that a script gives the card in the value piece, in the piece's format. Null
    * goes back to the value of the data.
    */
   private void showValue(Object value) {
      RichTitle title = getInfo().getRichTitle();

      if(title != null) {
         title.overrideRun(KpiCardNames.VALUE_RUN, TitleProperty.VALUE,
                           value == null ? RichTitle.INHERIT : value);
         // of a text written before
         title.overrideRun(KpiCardNames.VALUE_RUN, TitleProperty.FORMAT, RichTitle.INHERIT);
      }
   }

   public void setPopComponent(String popView) {
      getInfo().setPopOption(TextVSAssemblyInfo.POP_OPTION);
      getInfo().setPopComponent(popView);
   }

   public void setPopComponentValue(String popView) {
      getInfo().setPopOptionValue(TextVSAssemblyInfo.POP_OPTION);
      getInfo().setPopComponentValue(popView);
   }

   public String getPopComponent() {
      return getInfo().getPopComponent();
   }

   public void setPopLocation(String popLocation) {

      if("CENTER".equals(popLocation)) {
         getInfo().setPopLocation(PopLocation.CENTER);
      }
      else if ("MOUSE".equals(popLocation)) {
         getInfo().setPopLocation(PopLocation.MOUSE);
      }
      else {
         throw new IllegalArgumentException("Invalid PopLocation");
      }
   }

   public String getPopLocation() { return getInfo().getPopLocation().value; }

   /**
    * Set a presenter on a cell.
    */
   public void setPresenter(Object p) {
      Object pobj = JavaScriptEngine.unwrap(p);

      try {
         pobj = JavaScriptEngine.unwrap(pobj);

         // if it is Presenter? convert to PresenterRef
         if(pobj instanceof Presenter) {
            Presenter presenter = (Presenter) pobj;
            PresenterRef pr = new PresenterRef();
            pr.setName(presenter.getClass().getName());
            Class stopCls = pr.getClass().getSuperclass();

            // find the first non-presenter as the stop class
            while(Presenter.class.isAssignableFrom(stopCls)) {
               stopCls = stopCls.getSuperclass();
            }

            BeanInfo info = Introspector.getBeanInfo(pr.getClass(), stopCls);
            java.beans.PropertyDescriptor[] descs = info.getPropertyDescriptors();

            // only read/write properties are included
            for(int i = 0; i < descs.length; i++) {
               try {
                  String name = descs[i].getName();

                  if(name == null) {
                     continue;
                  }

                  if(descs[i].getReadMethod() != null) {
                     Method m = descs[i].getReadMethod();
                     Object value = m.invoke(presenter, new Object[0]);
                     pr.setParameter(name, value);
                  }
               }
               catch(Exception ex1) {
                  // ignore it
               }
            }

            pobj = pr;
         }

         if(pobj != null && !(pobj instanceof PresenterRef)) {
            pobj = PropertyDescriptor.convert(pobj, PresenterRef.class);
         }

         getInfo().getFormat().getUserDefinedFormat().setPresenter((PresenterRef) pobj);
      }
      catch(Exception ex) {
         LOG.error("Failed to set text presenter: [" + p + "]", ex);
      }
   }

   /**
    * Get the assembly info of current text.
    */
   TextVSAssemblyInfo getInfo() {
      if(getVSAssemblyInfo() instanceof TextVSAssemblyInfo) {
         return (TextVSAssemblyInfo) getVSAssemblyInfo();
      }

      return new TextVSAssemblyInfo();
   }

   private final RichTitleHost titleHost = new RichTitleHost() {
      @Override
      protected RichTitle getRichTitle() {
         return getInfo().getRichTitle();
      }

      @Override
      protected String getName() {
         return getAssembly();
      }

      @Override
      protected boolean isRichTitleActive() {
         return getInfo().isRichTitleActive();
      }

      @Override
      protected String getSpokenTitle() {
         return getInfo().getScriptSpokenTitle();
      }
   };
   // the objects and functions only a card has, beside titleAltText
   private final Map<String, Object> cardMembers = Map.of(
      KpiCardNames.CARD, new KpiCardScriptable(this),
      KpiCardNames.FIELD, new KpiCardFieldScriptable(this),
      "titleRun", new ScriptFunction(this, TextVSAScriptable.class, "titleRun", Object.class),
      "titleCell", new ScriptFunction(this, TextVSAScriptable.class, "titleCell",
                                      Object.class, Object.class));

   private static final String ALT_TEXT = "titleAltText";
   private static final Logger LOG =
      LoggerFactory.getLogger(TableDataVSAScriptable.class);
}
