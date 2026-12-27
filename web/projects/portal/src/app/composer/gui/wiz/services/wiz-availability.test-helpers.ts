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
import { Provider } from "@angular/core";
import { WizAvailabilityService } from "./wiz-availability.service";

/**
 * A WizAvailabilityService as on a server with the wiz service (wiz migration D34), with agent
 * pairing on unless told otherwise. Specs of the wiz controls use it to test what an enterprise
 * server shows; without it a spec sees what a community server shows.
 */
export function wizAvailable(pairingEnabled = true): WizAvailabilityService {
   const availability = new WizAvailabilityService();
   availability.applyServerProperties({ wizAvailable: true });
   availability.pairingEnabled = pairingEnabled;
   return availability;
}

/** Provides {@link wizAvailable} in place of the root service. */
export function provideWizAvailable(pairingEnabled = true): Provider {
   return { provide: WizAvailabilityService, useFactory: () => wizAvailable(pairingEnabled) };
}
