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
import { HttpClient } from "@angular/common/http";
import { Observable } from "rxjs";
import { map } from "rxjs/operators";
import { KPI_CARD } from "../../../vsobjects/dialog/rich-title/rich-title-capabilities";
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";
import { openRichTitleDialog, RichTitleLauncherDeps } from "../../../vsobjects/dialog/rich-title/rich-title-launcher";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import { KPI_CARD_PIECES, KpiCardModel, KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { draftOf } from "../../data/vs/kpi-card-preview-model";
import { TextGeneralPaneModel } from "../../data/vs/text-general-pane-model";
import { asksFor } from "./kpi-card-checks";

const TITLE_URI = "../api/composer/vs/kpi-card/title";

export interface KpiCardAdvancedArgs {
   runtimeId: string;
   assemblyName: string;
   variableValues: string[];
   pane: KpiCardPaneModel;
   data: DataOutputPaneModel;
   general: TextGeneralPaneModel;
}

/**
 * Asks for the title of the present settings; with a draft from Advanced, for the form that
 * belongs to it.
 */
export function cardTitle(http: HttpClient, pane: KpiCardPaneModel,
                          advanced?: RichTitleDraft): Observable<KpiCardPaneModel>
{
   const { card, baseCard, title, restored } = pane;
   const request = { pane: { card, baseCard, title, restored }, ...(advanced ? { advanced } : {}) };
   return http.post<KpiCardPaneModel>(TITLE_URI, JSON.parse(JSON.stringify(request))).pipe(
      map(answer => {
         if(!answer?.title) {
            throw new Error("no title");
         }

         return answer;
      }));
}

/** Tells one state of the form from another, as far as its title goes. */
export function titleKey(pane: KpiCardPaneModel): string {
   return JSON.stringify([pane.card, pane.restored]);
}

/** Opens the title dialog on a card's title; nothing changes until its OK. */
export function openCardAdvanced(deps: RichTitleLauncherDeps, args: KpiCardAdvancedArgs,
                                 title: RichTitleDraft, onDraft: (draft: RichTitleDraft) => void): void
{
   const { pane, data, general } = args;
   openRichTitleDialog(deps, {
      runtimeId: args.runtimeId,
      objectId: args.assemblyName,
      variableValues: args.variableValues,
      seed: {
         draft: title, rich: true, scriptSetsTitle: !!pane.scriptSetsTitle,
         scriptRunNames: pane.scriptRunNames ?? []
      },
      overrides: draftOf(pane, data, general),
      capabilities: KPI_CARD,
      accent: pane.card.accent ?? pane.defaultAccent
   }, result => onDraft(result.draft));
}

/**
 * Makes the server's answer to an edited title the form's new base.
 * @param sent the settings the answer was worked out from; what was typed since is kept.
 */
export function takeAdvanced(pane: KpiCardPaneModel, answer: KpiCardPaneModel, sent: KpiCardModel): void {
   const typed = Object.keys(pane.card)
      .filter(key => JSON.stringify(pane.card[key]) !== JSON.stringify(sent[key]))
      .reduce((all, key) => ({ ...all, [key]: pane.card[key] }), {});
   Object.assign(pane, { ownText: [], ownRules: [] }, answer, { card: { ...answer.card, ...typed }, restored: [] });
}

/** The same without an answer, so that a failed request loses nothing but the texts read back. */
export function keepAdvanced(pane: KpiCardPaneModel, draft: RichTitleDraft, sent: KpiCardModel): void {
   const ids = new Set(draft.cells.flatMap(cell => cell.runs).map(run => run.id));
   Object.assign(pane, {
      title: draft, baseCard: sent, edited: true, restored: [], ownText: [], ownRules: [],
      missing: KPI_CARD_PIECES.filter(piece => asksFor(sent, piece) && !ids.has(piece))
   });
}
