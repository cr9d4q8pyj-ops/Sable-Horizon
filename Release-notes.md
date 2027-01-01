# Create: Sable Horizon 1.0.0beta | Rail to Runway

**Minecraft Java 1.21.1 · NeoForge · Java 21 · Beta**

**This release requires Create, Sable and Create: Aeronautics.** Flight Control is optional. Use the same `sablehorizon-1.21.1-1.0.0beta.jar` with or without Flight Control.

The PX-01 pulls into platform 1 as the RF-02 passes on track 2. Follow the yellow line to the gate, check that the S1 is at its stand and press the button. You have about 25 seconds to board. A busy runway will keep the aircraft waiting.

That is one connection you can try in the optional 松溪空铁联运 demo world. In your own world, you can wire the station’s arrival signal through a Create redstone delay and decide when to release the next flight.

## What changed since 0.8.0

- **Drive a whole train.** Select physical bogeys with the Orbit Linker. Coupled cars share one dispatch entry. Switch cabs at a stop and use A or D to choose a branch when driving manually.
- **Schedule an overtake.** Plan stops and through stations on the Radar Scanner or drive a route once to record it. Run repeating services, stop at red signals and check for conflicting routes. Adjust services and section speed limits at the dispatch desk.
- **Fly from taxi to touchdown.** Hand-fly fixed-wing aircraft or schedule departures, landings and return trips. Airships adjust speed for terrain and braking distance. Set defaults and individual legs in the cockpit. Xaero’s World Map can show vehicles, stations, flight paths and tracks.
- **Use MAX on all three vehicle types.** Lift the cruise speed cap on straight stretches. Automatic trains slow before a bend and wait for the last car to clear it before accelerating. Aircraft and airships slow for turns and approaches. Manual warning-only mode still permits derailments.
- **Build a connection with redstone.** A stopped train powers its station. Enable “Wait for signal” on the flight schedule and feed the underside of a regular aircraft station. The demo radar gate also offers passenger confirmation and direct release.
- **Meet the airport crew.** One orange cat captain and one Samoyed first officer can serve per world. Feed them, say hello or sneak and right-click with an empty hand to take a short walk. Both have their own animations and sounds and cannot be tamed. Fifteen blocks now use material-specific sounds.

## Required software and mods

| Component | Compatibility | Recommended |
| --- | --- | --- |
| Minecraft Java Edition | 1.21.1 only | 1.21.1 |
| Java | Use Java 21 | 21 |
| NeoForge | 21.1.248 or later in 21.1.x | 21.1.248 |
| Create | 6.0.10 or later in 6.0.x | 6.0.10 |
| Sable | 2.0.4 or later in 2.0.x | 2.0.6 |
| Create: Aeronautics | 1.3.3 or later in 1.3.x | Aeronautics Bundled 1.3.3 |

Obtain third-party mods separately. We recommend `create-aeronautics-bundled-1.21.1-1.3.3.jar`, which contains Aeronautics, Simulated and Offroad 1.3.3. **Do not install a second copy of Simulated.** This setup includes the dependencies for crafting the Navigation Schedule and Vehicle Station in survival.

## Optional mods and demo worlds

| Feature | Add to the required setup |
| --- | --- |
| Physical trains and the 松溪空铁联运 demo | Create Simurail 0.1.4+mc1.21.1 |
| Flight Control integration with compatible Aeronautics propellers | Create: Flight Control 0.6.2. The native cockpit works without it |
| 松溪联航 flight demo | Create: Flight Control 0.6.2 and Create Propulsion: Simulated 2.1 |
| Map overlays | Xaero’s World Map 1.47.0 on the client. Radar and onboard planning work without it |

The compatibility ranges above come from the mod’s loader metadata. Rail and propeller integration also check specific upstream interfaces. Use the recommended versions where possible.

## Upgrading

Exit the game and back up your world. Remove the old Sable Horizon JAR and any separately installed copy of Simulated before adding Aeronautics Bundled and the new game JAR. Keep only one copy of Sable Horizon in the mods folder. The `-sources.jar` file is for developers. Match gameplay mods on client and server, keep other mods that supply existing blocks, and extract demo worlds to separate new folders.

Stations, schedules and speed settings carry over from 0.9.0-alpha.24. To try MAX, stop and save the new setting in the cockpit. Multiplayer testing focused on local connections. Vehicle synchronization on high-latency public servers still needs testing.
