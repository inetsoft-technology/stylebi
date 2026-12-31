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
package inetsoft.web.composer.vs.objects.controller;

import inetsoft.analytic.composition.event.VSEventUtil;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.uql.asset.AbstractSheet;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleLocalization;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import org.jsoup.Jsoup;

import java.awt.*;
import java.util.regex.Pattern;

/**
 * What the composer does to a KPI card beyond editing a text: creating one, turning a text into
 * one and back, and fitting its height after an edit.
 */
public final class KpiCardService {
   private KpiCardService() {
   }

   /**
    * Creates a card without data, which is not yet added to the dashboard.
    * @param type the type of the new object, which must be a text.
    * @return the card, or null when a new object of the dashboard isn't modern.
    */
   public static VSAssembly createCard(RuntimeViewsheet rvs, int type) {
      Viewsheet vs = rvs.getViewsheet();

      if(vs == null || type != AbstractSheet.TEXT_ASSET ||
         vs.getVSAssemblyInfo().getVizMark() == null)
      {
         return null;
      }

      VSAssembly assembly = VSEventUtil.createVSAssembly(rvs, type);
      TextVSAssemblyInfo info = (TextVSAssemblyInfo) assembly.getVSAssemblyInfo();
      makeCard(info);
      info.setPixelSize(new Dimension(KpiCard.DEFAULT_WIDTH, KpiCard.DEFAULT_HEIGHT));
      return assembly;
   }

   /**
    * Turns a text into a card or a card into plain text.
    * @param info a copy of the info of the text, changed in place.
    * @param card true for a card.
    * @return false if the text can't be turned, and then nothing is changed.
    */
   public static boolean changeMode(TextVSAssemblyInfo info, boolean card) {
      if(!card) {
         if(!info.isCard()) {
            return false;
         }

         makeText(info);
         return true;
      }

      if(!canBeCard(info)) {
         return false;
      }

      makeCard(info);
      setHeight(info, contentHeight(info));
      return true;
   }

   /**
    * Check whether a text can be turned into a card: a modern text that is bound, or that shows
    * a text of its own.
    */
   public static boolean canBeCard(TextVSAssemblyInfo info) {
      String text = info.getTextValue();

      return !info.isCard() && isModern(info) && !VSUtil.isScriptValue(text) &&
         (isBound(info) || text != null && !plainText(text).isBlank() && !isParameter(text) &&
            // the label is what the text shows
            !VSUtil.isScriptValue(plainText(text)));
   }

   /**
    * Check whether a modern text only shows a parameter, which a card can't take as its label.
    */
   public static boolean isParameterText(TextVSAssemblyInfo info) {
      return !info.isCard() && isModern(info) && !isBound(info) &&
         isParameter(info.getTextValue());
   }

   /**
    * Check whether a modern text shows an expression as its words, which a card would run as its
    * label. One that is stored as an expression doesn't count.
    */
   public static boolean isExpressionText(TextVSAssemblyInfo info) {
      String text = info.getTextValue();
      return !info.isCard() && isModern(info) && !isBound(info) &&
         !VSUtil.isScriptValue(text) && VSUtil.isScriptValue(plainText(text));
   }

   // as it is stored, or without its markup
   private static boolean isParameter(String text) {
      return VSUtil.isVariableValue(text) || VSUtil.isVariableValue(plainText(text));
   }

   /**
    * Get what {@link #afterEdit} compares a card with. Called before an edit in place.
    * @return a copy of the card's info, or null for any other object.
    */
   public static TextVSAssemblyInfo beforeEdit(VSAssembly assembly) {
      return assembly.getVSAssemblyInfo() instanceof TextVSAssemblyInfo info && info.isCard() ?
         info.clone(false) : null;
   }

   /**
    * Fits the height of a card after a composer edit, if the edit changed the height its content
    * needs. An author's height stays, and so does the height of a card that isn't modern.
    * @param before the info before the edit, or null to do nothing.
    * @return true if the height was changed here.
    */
   public static boolean afterEdit(VSAssembly assembly, TextVSAssemblyInfo before) {
      if(before == null || !(assembly.getVSAssemblyInfo() instanceof TextVSAssemblyInfo info) ||
         !info.isCard() || !isModern(info) || info.isUserSize())
      {
         return false;
      }

      int height = contentHeight(info);

      // a new card has its height already, but not yet its place in the tab
      if(before.isCard() && height == contentHeight(before) ||
         !before.isCard() && height == before.getPixelSize().height)
      {
         return false;
      }

      boolean changed = setHeight(info, height);

      if(assembly.getContainer() instanceof TabVSAssembly tab &&
         tab.getVSAssemblyInfo() instanceof TabVSAssemblyInfo tabInfo &&
         tabInfo.getBottomTabsValue())
      {
         TabVSAssemblyInfo.repositionChildForBottomTabs(tabInfo, info, info.getPixelSize());
      }

      return changed;
   }

   private static void makeCard(TextVSAssemblyInfo info) {
      KpiCard card = new KpiCard();
      card.setLabel(label(info));
      info.setKpiCard(card);
      info.setRichTitle(KpiCardLayouts.build(card));
      info.seedCardChrome();
      info.setUserSize(false);
   }

   private static void makeText(TextVSAssemblyInfo info) {
      String label = info.getKpiCard().getLabel();

      // the label is all the text an unbound card has
      if(!isBound(info) && label != null && !label.equals(label(info)) && !readsCard(label)) {
         info.setTextValue(label);
      }

      info.clearCardChrome();
      info.setKpiCard(null);
      info.setRichTitle(null);
      RichTitleLocalization.prune(info.getViewsheet(), info.getName(), null);
   }

   // the label a text gets when it becomes a card
   private static String label(TextVSAssemblyInfo info) {
      if(isBound(info)) {
         return info.getScalarBindingInfo().getColumnValue();
      }

      return NEW_TEXT.equals(info.getTextValue()) ?
         Catalog.getCatalog().getString("Label") : plainText(info.getTextValue());
   }

   // the words a browser shows for a text, on one line
   private static String plainText(String text) {
      return text == null || !MARKUP.matcher(text).find() ? text :
         Jsoup.parseBodyFragment(text).text();
   }

   // a plain text has no card values
   private static boolean readsCard(String label) {
      return VSUtil.isScriptValue(label) && CARD_NAMES.matcher(label).find();
   }

   private static boolean isBound(TextVSAssemblyInfo info) {
      ScalarBindingInfo binding = info.getScalarBindingInfo();
      return binding != null && !binding.isEmpty() && !Tool.isEmptyString(binding.getColumnValue());
   }

   private static boolean isModern(TextVSAssemblyInfo info) {
      return info.getRichTitleContext().modern;
   }

   private static int contentHeight(TextVSAssemblyInfo info) {
      return info.getCardContentHeight(info.getPixelSize().width);
   }

   private static boolean setHeight(TextVSAssemblyInfo info, int height) {
      Dimension size = info.getPixelSize();
      Dimension layout = info.getLayoutSize(false);

      if(layout != null) {
         info.setLayoutSize(new Dimension(layout.width, height));
      }

      info.setPixelSize(new Dimension(size.width, height));
      return size.height != height;
   }

   // the text of a text from the toolbox
   private static final String NEW_TEXT = "text";
   private static final Pattern MARKUP = Pattern.compile("[<&\\r\\n]");
   private static final Pattern CARD_NAMES = Pattern.compile("\\b(?:card|field)\\b");
}
