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
import { NotificationsComponent } from "./notifications.component";
import { NotificationsHostService } from "./notifications-host.service";

describe("NotificationsHostService", () => {
   const host = () => ({ info: vi.fn() } as unknown as NotificationsComponent);

   it("does nothing when no host is registered", () => {
      expect(() => new NotificationsHostService().info("hello")).not.toThrow();
   });

   it("shows an info toast in the registered host", () => {
      const service = new NotificationsHostService();
      const h = host();
      service.register(h);
      service.info("hello");

      expect(h.info).toHaveBeenCalledWith("hello");
   });

   it("stops showing toasts after the host is unregistered", () => {
      const service = new NotificationsHostService();
      const h = host();
      service.register(h);
      service.unregister(h);
      service.info("hello");

      expect(h.info).not.toHaveBeenCalled();
   });

   it("ignores the unregister of a host that was replaced", () => {
      const service = new NotificationsHostService();
      const oldHost = host();
      const newHost = host();
      service.register(oldHost);
      service.register(newHost);
      service.unregister(oldHost);
      service.info("hello");

      expect(newHost.info).toHaveBeenCalledWith("hello");
      expect(oldHost.info).not.toHaveBeenCalled();
   });
});
