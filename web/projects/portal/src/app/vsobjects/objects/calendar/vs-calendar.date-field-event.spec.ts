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

import { createCalendarComponent } from "./vs-calendar.component.test-helpers";

/**
 * Bug #85437: the Date field commit is sent as a CalendarSelectionEvent. The server reads the JSON
 * into the Immutables class inetsoft.web.viewsheet.event.calendar.CalendarSelectionEvent, which
 * refuses a missing required attribute ("required attributes are not set [currentDate1]").
 *
 * The attributes of that class (from CalendarSelectionEvent.java): currentDate1, currentDate2,
 * dates, eventSource, quickRange. A @Nullable attribute may be null or absent; the one required
 * attribute is `dates`. The Java side is covered by CalendarSelectionEventJsonTest.
 */
const JAVA_ATTRIBUTES = ["currentDate1", "currentDate2", "dates", "eventSource", "quickRange"];
const JAVA_REQUIRED = ["dates"];

describe("Date field commit event", () => {
   function commit(value: any, quickRange: string | null) {
      const {comp, socket} = createCalendarComponent({model: {dateField: true} as any});
      comp.onDateFieldCommit({value, quickRange} as any);
      expect(socket.sendEvent).toHaveBeenCalledTimes(1);
      const [uri, event] = socket.sendEvent.mock.calls[0];
      expect(uri).toBe("/events/calendar/applyCalendar/Calendar1");
      // what goes on the wire
      return JSON.parse(JSON.stringify(event));
   }

   function expectServerReadable(json: any) {
      for(const required of JAVA_REQUIRED) {
         expect(json[required]).toBeDefined();
         expect(json[required]).not.toBeNull();
      }

      expect(Array.isArray(json.dates)).toBe(true);

      for(const key of Object.keys(json)) {
         expect(JAVA_ATTRIBUTES).toContain(key);
      }
   }

   it("a quick range sends its id and the days, and every required attribute", () => {
      const json = commit({start: "2024-09-10", end: "2024-09-16", token: "last7days"}, "last7days");
      expectServerReadable(json);
      expect(json.quickRange).toBe("last7days");
      expect(json.dates).toEqual(["d2024-8-10", "d2024-8-16"]);
   });

   it("a range pick, a single date and a begin-only pick send no quick range", () => {
      for(const value of [{start: "2024-09-10", end: "2024-09-16"},
                          {start: "2024-09-10", end: "2024-09-10"},
                          {start: "2024-09-10", end: null}]) {
         const json = commit(value, null);
         expectServerReadable(json);
         expect(json.quickRange).toBeUndefined();
      }
   });

   it("the Date field has no month position: currentDate1 and currentDate2 are null, never a bogus month", () => {
      const json = commit({start: "2024-09-10", end: "2024-09-16"}, null);
      expect(json.currentDate1).toBeNull();
      expect(json.currentDate2).toBeNull();
   });
});

describe("Date field server message", () => {
   const model = (start: string) =>
      ({dateField: true, objectFormat: {}, titleFormat: {}, selectedStart: start,
        selectedEnd: "2024-09-16", quickRangeToken: null}) as any;

   it("stays for the result of the commit and goes when the selection changes again", () => {
      const {comp} = createCalendarComponent({model: {dateField: true} as any});
      comp.processCalendarSelectionResultCommand({message: "limited"} as any);
      comp.model = model("2024-09-10");
      comp.model = model("2024-09-10");
      expect(comp.dateFieldMessage).toBe("limited");

      comp.model = model("2024-09-01");
      expect(comp.dateFieldMessage).toBeNull();
   });
});
