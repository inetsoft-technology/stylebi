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
package inetsoft.web.composer.vs.kpicard;

import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;
import inetsoft.web.composer.vs.richtitle.*;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Stream;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames.*;

/**
 * Turns the form of a KPI card into settings and a title, and back.
 */
public final class KpiCardForm {
   private KpiCardForm() {
   }

   /**
    * Opens the form on a card.
    */
   public static KpiCardPaneModel open(TextVSAssemblyInfo info) {
      RichTitle title = info.getRichTitle() == null ?
         KpiCardLayouts.build(info.getKpiCard()) : info.getRichTitle().clone();
      title.repairRunIds();
      TextVSAssemblyInfo bare = info.clone(true);
      KpiCard plain = info.getKpiCard().clone();
      plain.setAccent(null);
      bare.setKpiCard(plain);
      VizContext context = info.getRichTitleContext();
      Locale locale = Catalog.getCatalog().getLocale();

      return pane(info.getKpiCard(), title, KpiCardPaneModel.builder()
         .marked(context.modern)
         .defaultAccent(KpiCardModel.hex(bare.getRichTitleAccent(context.dark)))
         .locale(locale == null ? null : locale.toString())
         .scriptSetsTitle(RichTitleScriptScan.setsTitle(info) ? Boolean.TRUE : null)
         .scriptRunNames(RichTitleScriptScan.runNames(info))
         .build());
   }

   /**
    * Makes the present state of the form its new base.
    * @param advanced the title Advanced was closed with, whose texts, icon and trend go into the
    *                 settings, or null for the present one.
    */
   public static KpiCardPaneModel rebase(KpiCardPaneModel pane, RichTitleDraft advanced) {
      KpiCard card = baseCard(pane).clone();
      pane.card().applyTo(card);
      RichTitle title;

      if(advanced == null) {
         title = title(pane, card);
      }
      else {
         title = RichTitleDrafts.toRichTitle(advanced);
         KpiCardLayouts.readBack(card, title);
      }

      return pane(card, title, pane);
   }

   /**
    * Puts the form into a copy of the card's info.
    * @param info the info, changed in place; the scripts' changes to its title stay.
    */
   public static void apply(KpiCardPaneModel pane, TextVSAssemblyInfo info) {
      if(pane == null || pane.card() == null || !info.isCard()) {
         return;
      }

      RichTitle stored = info.getRichTitle();
      KpiCard card = info.getKpiCard();
      KpiCard before = card.clone();
      pane.card().applyTo(card);
      // a form without a title goes on from the stored one
      RichTitle title = pane.title() != null || stored == null ? title(pane, card) :
         title(before, stored.clone(), card, pane.restored());

      if(stored != null) {
         title.takeOverrides(stored);
      }

      info.setRichTitle(title);
   }

   private static RichTitle title(KpiCardPaneModel pane, KpiCard card) {
      return title(baseCard(pane), RichTitleDrafts.toRichTitle(pane.title()), card,
                   pane.restored());
   }

   private static KpiCard baseCard(KpiCardPaneModel pane) {
      return (pane.baseCard() == null ? pane.card() : pane.baseCard()).toCard();
   }

   /**
    * Works out the title of changed settings.
    * @param base     the settings the title belongs to.
    * @param title    the title, changed in place unless the layout is another one.
    * @param card     the changed settings.
    * @param restored the deleted pieces to put back.
    * @return the title, made anew for another layout.
    */
   static RichTitle title(KpiCard base, RichTitle title, KpiCard card, List<String> restored) {
      if(base.getLayout() != card.getLayout()) {
         return KpiCardLayouts.build(card);
      }

      KpiCardLayouts.update(title, base, card);

      Set<String> asked = KpiCardLayouts.pieces(card);
      restored.stream().filter(asked::contains)
         .forEach(id -> KpiCardLayouts.addPiece(title, card, id));
      return title;
   }

   private static KpiCardPaneModel pane(KpiCard card, RichTitle title, KpiCardPaneModel rest) {
      KpiCardModel model = KpiCardModel.of(card);
      RichTitle fresh = KpiCardLayouts.build(card);
      List<String> missing = KpiCardLayouts.pieces(card).stream()
         .filter(id -> !KpiCardLayouts.hasPiece(title, id)).toList();

      return KpiCardPaneModel.builder().from(rest)
         .card(model).baseCard(model)
         .title(RichTitleDrafts.fromRichTitle(title))
         .edited(KpiCardLayouts.isEdited(title, card))
         .missing(missing).restored(List.of())
         .ownText(changed(title, fresh, OWN_TEXT, KpiCardForm::content))
         .ownRules(changed(title, fresh, RULED, run -> rules(run, card)))
         .build();
   }

   private static List<String> changed(RichTitle title, RichTitle fresh, List<String> ids,
                                       Function<TitleRun, Object> part)
   {
      return ids.stream()
         .filter(id -> title.getRun(id) != null && fresh.getRun(id) != null &&
            !Objects.equals(part.apply(title.getRun(id)), part.apply(fresh.getRun(id))))
         .toList();
   }

   // what a field of the form replaces in a piece
   private static Object content(TitleRun run) {
      List<Object> parts = new ArrayList<>(List.of(run.getClass()));

      if(run instanceof TextRun text) {
         parts.add(text.getValue().getDValue());

         if(WORDS.contains(run.getId())) {
            return parts;
         }

         parts.add(text.getFormat());
         parts.add(text.isSigned());
      }
      else if(run instanceof ProgressRun bar) {
         parts.add(bar.getValue().getDValue());
         parts.add(bar.getTarget().getDValue());
      }

      parts.add(run.getDriver() == null ? null : run.getDriver().getDValue());
      return parts;
   }

   // the seeded pair is the same whatever type its zero has
   private static Object rules(TitleRun run, KpiCard card) {
      RunHighlightGroup group = run.getHighlightGroup();
      Polarity polarity = TARGET_RUN.equals(run.getId()) && card.getTargetPolarity() != null ?
         card.getTargetPolarity() : card.getPolarity();
      return group == null || group.isEmpty() ? "none" :
         polarity.isSeeded(group) ? "seeded" : "own";
   }

   // the pieces whose field writes their text only
   private static final List<String> WORDS = List.of(LABEL_RUN, UNIT_RUN, COMPARE_LABEL_RUN);
   private static final List<String> RULED =
      List.of(DIRECTION_RUN, CHANGE_RUN, TARGET_RUN, TARGET_LABEL_RUN);
   private static final List<String> OWN_TEXT =
      Stream.concat(WORDS.stream(), RULED.stream()).toList();
}
