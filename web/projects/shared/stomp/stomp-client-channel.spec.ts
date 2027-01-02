/*
 * This file is part of StyleBI.
 * Copyright (C) 2027  InetSoft Technology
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
import { Subject } from "rxjs";
import { describe, expect, it, vi } from "vitest";
import { StompClientChannel } from "./stomp-client-channel";

function client() {
   return {subscribe: vi.fn(() => ({unsubscribe: vi.fn()})), send: vi.fn()} as any;
}

describe("StompClientChannel reconnected", () => {
   it("emits when the connection is restored, not when it is first made", () => {
      const clients = new Subject<any>();
      const channel = new StompClientChannel(clients);
      const reconnected = vi.fn();
      channel.reconnected.subscribe(reconnected);
      channel.subscribe("/user/schedule-changed");

      clients.next(client());
      expect(reconnected).not.toHaveBeenCalled();

      clients.next(null);
      expect(reconnected).not.toHaveBeenCalled();

      const next = client();
      clients.next(next);
      expect(reconnected).toHaveBeenCalledTimes(1);
      expect(next.subscribe).toHaveBeenCalledWith("/user/schedule-changed", expect.any(Function));
   });
});
