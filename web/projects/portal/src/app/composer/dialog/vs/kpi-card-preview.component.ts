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
import { HttpClient, HttpHeaders, HttpResponse } from "@angular/common/http";
import { Component, DoCheck, EventEmitter, Input, OnDestroy, OnInit, Output } from "@angular/core";
import { EMPTY, Observable, of, Subject, Subscription, timer } from "rxjs";
import { catchError, map, switchMap } from "rxjs/operators";
import { Tool } from "../../../../../../shared/util/tool";
import { SafeFontDirective } from "../../../vsobjects/directives/safe-font.directive";
import { VSKpiCard } from "../../../vsobjects/objects/output/text/vs-kpi-card.component";
import { RichTitleDraft } from "../../../vsobjects/dialog/rich-title/rich-title-draft";
import { DataOutputPaneModel } from "../../data/vs/data-output-pane-model";
import { KpiCardPaneModel } from "../../data/vs/kpi-card-model";
import { draftOf, KpiCardPreviewModel, KpiCardPreviewRequest } from "../../data/vs/kpi-card-preview-model";
import { TextGeneralPaneModel } from "../../data/vs/text-general-pane-model";
import { cardErrors } from "./kpi-card-checks";

const PREVIEW_URI = "../api/composer/vs/kpi-card/preview/";
const PREVIEW_DELAY = 400;
const NOT_AVAILABLE = "_#(js:The preview is not available.)";

interface Answer {
   model: KpiCardPreviewModel | null;
   // null for a read that was cancelled
   error: string | null;
}

/** The card as OK would make it, asked for again whenever the form has changed. */
@Component({
   selector: "kpi-card-preview",
   templateUrl: "kpi-card-preview.component.html",
   styleUrls: ["kpi-card-preview.component.scss"],
   imports: [VSKpiCard, SafeFontDirective]
})
export class KpiCardPreview implements OnInit, DoCheck, OnDestroy {
   @Input() pane: KpiCardPaneModel;
   @Input() data: DataOutputPaneModel;
   // name, size and padding of the General tab
   @Input() general: TextGeneralPaneModel | null = null;
   @Input() runtimeId: string;
   @Input() assemblyName: string;
   // the form isn't complete for a moment, so nothing is asked and nothing older is shown
   @Input() paused: boolean = false;
   @Output() answered = new EventEmitter<KpiCardPreviewModel>();

   // the last good picture, which stays while a newer one is awaited
   preview: KpiCardPreviewModel | null = null;
   error: string | null = null;
   busy: boolean = false;
   // a field can't be used, so the picture is that of the last usable form
   waiting: boolean = false;
   private asked: string | null = null;
   private askedTitle: RichTitleDraft | null = null;
   private queue = new Subject<{ request: KpiCardPreviewRequest | null, now: boolean }>();
   private subscription: Subscription;

   constructor(private http: HttpClient) {
   }

   ngOnInit(): void {
      this.subscription = this.queue.pipe(
         switchMap(({ request, now }) => !request ? EMPTY : (now ? of(0) : timer(PREVIEW_DELAY)).pipe(
            switchMap(() => this.ask(request, true))))
      ).subscribe(answer => this.take(answer));
   }

   // the fields write into the models without an event
   ngDoCheck(): void {
      this.waiting = Object.keys(cardErrors(this.pane.card)).length > 0;

      if(this.paused) {
         if(this.asked !== "") {
            this.asked = "";
            this.busy = true;
            this.queue.next({ request: null, now: true });
         }

         return;
      }

      const draft = this.waiting ? null : draftOf(this.pane, this.data, this.general);

      if(!draft) {
         this.busy = this.busy && this.asked !== "";
         return;
      }

      const key = JSON.stringify(draft);

      // the base title is replaced as a whole, never changed
      if(key === this.asked && this.pane.title === this.askedTitle) {
         return;
      }

      const now = this.asked === null;
      this.asked = key;
      this.askedTitle = this.pane.title;
      this.busy = true;
      this.queue.next({ request: { ...draft, pane: { ...draft.pane, title: this.pane.title } }, now });
   }

   ngOnDestroy(): void {
      this.subscription.unsubscribe();
   }

   private ask(request: KpiCardPreviewRequest, again: boolean): Observable<Answer> {
      const uri = PREVIEW_URI + Tool.encodeURIPath(this.assemblyName) + "/" + Tool.byteEncode(this.runtimeId);
      const headers = new HttpHeaders({ "X-Requested-With": "XMLHttpRequest" });

      return this.http.post<KpiCardPreviewModel>(uri, request, { headers, observe: "response" }).pipe(
         // a read cancelled by someone else is worth a second try
         switchMap(response => response.status === 204 && again ?
            timer(PREVIEW_DELAY).pipe(switchMap(() => this.ask(request, false))) : of(answerOf(response))),
         catchError(error => of({ model: null, error: errorText(error) })));
   }

   private take({ model, error }: Answer): void {
      this.busy = false;

      if(model) {
         this.preview = model;
         this.error = model.error || null;
         this.answered.emit(model);
      }
      else {
         this.error = error ?? (this.preview ? this.error : NOT_AVAILABLE);
      }
   }
}

function answerOf(response: HttpResponse<KpiCardPreviewModel>): Answer {
   return { model: response.body, error: response.body || response.status === 204 ? null : NOT_AVAILABLE };
}

// a server's error page is no message
function errorText(error: any): string {
   const body = error?.error;
   const message = typeof body === "string" ? body : body?.message;
   return typeof message === "string" && message.trim() && !/^\s*</.test(message) ? message : NOT_AVAILABLE;
}
