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
import { NgZone } from "@angular/core";
import { of } from "rxjs";
import { ComposerClientService } from "./composer-client.service";

describe("ComposerClientService focus", () => {
   function create() {
      const connection = { subscribe: vi.fn(), send: vi.fn(), disconnect: vi.fn() };
      const client: any = { connect: vi.fn().mockReturnValue(of(connection)) };
      const zone = { run: (f: () => any) => f() } as unknown as NgZone;
      return { connection, service: new ComposerClientService(client, zone) };
   }

   it("should tell the server when focused while connected", () => {
      const { connection, service } = create();
      service.connect();

      service.focus();

      expect(connection.send).toHaveBeenCalledWith("/user/composer-client/focus", null, null);
   });

   it("should do nothing when not connected", () => {
      const { connection, service } = create();

      service.focus();

      expect(connection.send).not.toHaveBeenCalled();
   });
});
