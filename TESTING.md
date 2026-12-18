# Testing Frostfleee Library Modules

The library is tested through the mods that use it: Ragdoll Deaths' sections below test the client death ragdolls (its self-test runs them through the library), and Ragdoll Stuff's TESTING.md tests the server ragdolls. The library's own self-test (`./selftest-all.sh`) runs Ragdoll Deaths' scenes with the library alone.

## Setup

1. Run `./gradlew runClient` and create a **Creative, Superflat** world with cheats on.
2. Useful commands:
   - `/tick freeze` freezes time mid-death, so you can fly around the body. `/tick step 1` advances one tick. `/tick unfreeze` resumes.
   - `/kill @e[type=!player]` gives a death with **no direction** (the "crumple" animation).
   - Babies: add `{IsBaby:1b}` to zombie-type mobs, or `{Age:-24000}` to animals.
3. Check `config/ragdolldeaths.json` has `"bodyLifetimeTicks": 100` (Body Lifetime, used with Physics Bodies on and off).

**Automatic screenshots.** `./gradlew runClientGameTest -PvisualTests` opens a fresh flat test world by itself, stages a hit up close, a TNT blast, a fall off a ledge, a burning zombie falling 40 blocks and a body in a flowing channel, then closes. Screenshots land in `build/run/clientGameTest/screenshots`. It's a quick first look before the manual checks below.

**Every loader and game version.** `./selftest-all.sh all` starts the game once per release jar group (Fabric, Quilt, NeoForge and Forge, 1.21 to 26.3) with `-Dragdolldeaths.selftest=true`. Each run creates a world, kills sixteen mobs (zombie, skeleton, creeper, spider, cow, shulker, slime, villager, enderman, piglin, horse, wolf, cat, pillager, vindicator, pig) on a stone stage in the sky, carries one more body 90 blocks from where its mob died, kills the player, respawns, takes three screenshots, and prints one line: `PASS` when every mob became a physics body with nothing inside a block, the bodies were drawn, the dead player's body was there and followed by the death camera, it outlasted the body lifetime (Player Body Until Respawn), it was gone after the respawn, and the far-carried body was still drawn. With `EMF=1` in front, it runs with Entity Model Features and resource packs made for it (Fresh Animations, AL's packs) installed, then takes them out again. `EDGES=1` adds the oldest version of the groups built against a newer one; `./selftest.sh <loader> <-P...>` runs a single one (see `selftest-all.sh` for the values). Quilt runs start the game on the Quilt loader itself (`-PquiltRun`).

**Before calling a version finished:** `./release-check.sh` runs everything above, checks that nothing was left out, builds the release jars and checks them. It must end with `RELEASE CHECK PASSED`. `./release-check.sh --quick` is the fast version without the game.

## Situations

| Code | How to cause it |
|---|---|
| **F** | Hit it from the **front** (it faces you). |
| **B** | Hit it from **behind**. |
| **S** | Hit it from the **side**. |
| **N** | No direction: `/kill`. |
| **Fall** | `/summon <mob> ~ ~30 ~` and let it fall. |
| **W** | Kill it while it's **in water**. |
| **L** | Kill it while it's **in lava**. |
| **Air** | Kill it while it's **flying** (flyers only). |

## 1. Two-legged mobs: test F, B, S, N, Fall, W, L

- [x] Zombie (baby too)
- [x] Husk
- [x] Drowned
- [x] Zombie Villager
- [x] Villager (crossed arms)
- [x] Wandering Trader
- [x] Witch
- [x] Pillager (holding crossbow)
- [x] Vindicator (holding axe)
- [x] Evoker
- [x] Illusioner (`/summon illusioner`)
- [x] Piglin (baby too)
- [x] Piglin Brute
- [x] Zombified Piglin
- [x] Enderman (long limbs)
- [x] Iron Golem (heavy)
- [x] Giant (`/summon giant`, very large)
- [x] Copper Golem
- [x] Frog (F, N, Fall): flips onto its back like the armadillo, arms and legs curled up
- [x] Player in third person (`playerRagdolls` is on by default)
- [ ] Mannequin (`/summon mannequin`, 1.21.9 and later): a body like a player's, never bleeds

## 2. Skeletons, bones scatter: test F, B, S, N, Fall (W and L use the two-legged animation)

- [x] Skeleton (with a helmet on: `/item replace entity @e[type=skeleton,limit=1] armor.head with iron_helmet`)
- [x] Stray
- [x] Wither Skeleton
- [x] Bogged
- [x] Parched

## 3. Special deaths

- [x] Warden (F, N, Fall): kneels, holds the kneel, falls face down with arms stretched forward past its head
- [x] Snow Golem (F, N, W): body melts, pumpkin falls off backward and keeps its shape
- [x] Armadillo (F, N, Fall): flips onto its back, curls up

## 4. Four-legged mobs: test F, B, S, N, Fall, W, L

When hit from the front or back, the body must never tilt nose-up or nose-down, and neither end may sink into the ground. Hit several of the same mob: some should roll left and some right.

In every direction, the body lies flat on its side with nothing under the ground: no head, rump or legs sinking in, no nose- or tail-first tilt. The legs on the ground side should tuck up a little, never point down into the ground. Also kill a sitting wolf, cat and camel, a sleeping fox, a grazing sheep and a rearing horse: each should drop that pose and fall from standing.

- [x] Cow (baby too)
- [x] Mooshroom
- [x] Pig
- [x] Sheep (sheared and unsheared)
- [x] Goat
- [x] Horse (also with a saddle and a rider)
- [x] Donkey (with a chest)
- [x] Mule
- [x] Skeleton Horse
- [x] Zombie Horse
- [x] Llama (with a carpet)
- [x] Trader Llama
- [x] Camel (very tall; also while sitting)
- [x] Camel Husk
- [x] Wolf (also while sitting)
- [x] Cat (also while sitting)
- [x] Ocelot
- [x] Fox (also while sleeping)
- [x] Panda
- [x] Polar Bear
- [x] Hoglin
- [x] Zoglin
- [x] Sniffer (six legs)

## 4b. Creeper and Ravager: test F, B, S, N, Fall, W, L

- [x] Creeper: legs buckle out only a little, body sags, then tips over away from the hit
- [x] Ravager: sinks onto its belly with legs splayed, jaw falls open; the head stays up and never goes into the ground; never rolls

## 5. Spiders: test F, S, N, Fall, W, L

- [x] Spider: flips onto its back, legs curl about 70% (still spread apart), only a faint twitch
- [x] Cave Spider

## 6. Winged mobs: test Air, plus N on the ground

- [x] Bat (wings must go almost still)
- [x] Phantom (wings must go almost still)
- [x] Parrot, flying and sitting (wings must go almost still)
- [x] Bee
- [x] Chicken: F, N, Fall (wings must go almost still)

## 6b. Deaths in mid-air

Two ways to cause it:
- **Knocked off:** stand a mob on a tall pillar (10+ blocks) and kill it so the hit knocks it off.
- **Already falling:** `/summon zombie ~ ~25 ~` and shoot it on the way down.

The body must keep falling with its limbs trailing up, play its death only after it touches the ground, then rest until its Body Lifetime is up (5 s from death by default). Over the void it vanishes after 3 s.

- [x] A two-legged mob (zombie), both ways
- [x] A skeleton (it should only fall apart after landing)
- [x] A four-legged mob (cow or horse)
- [x] A spider
- [x] A creeper
- [x] A slime
- [x] A fall into the void (vanishes after 3 s)
- [x] A short drop of 1 block or less (should die normally, no falling phase)

## 7. Floaters: test Air, plus N on the ground

- [x] Allay (falls and spins down like a bat, wings go still, lies where it lands)
- [x] Vex (falls and spins down like a bat, wings go still, lies where it lands)
- [x] Blaze: F, L, Air (rods slow to a stop, drop one by one and lie flat around it; the head falls, bounces and rolls over onto one face, away from the hit)
- [x] Breeze: F, L, Air (the whirlwind flares, then unwinds and shrinks into the ground; the head drops and lands upright, still facing ahead, no rolling; the three rods fall flat)

## 8. Ghasts: test Air from high up, and over lava in the Nether

- [x] Ghast: falls until it lands, tentacles stream up
- [x] Happy Ghast

## 9. Water mobs: test W, and on land (out of water)

- [x] Cod
- [x] Salmon
- [x] Tropical Fish
- [x] Pufferfish
- [x] Tadpole
- [x] Squid
- [x] Glow Squid
- [x] Dolphin
- [x] Guardian: W, on land (spikes shoot out, tail lashes without coming apart, rolls belly-up as the spikes sink in; on land flops twice and rolls onto its side, away from the hit)
- [x] Elder Guardian: W, on land (same as the guardian, slower and heavier)
- [x] Axolotl
- [x] Turtle (baby too)
- [x] Nautilus: W, on land, baby too (pulls its body into the shell; in water the shell turns its opening up and floats away; on land it rocks and tips onto its side)
- [x] Zombie Nautilus: W, on land (the rotten body slumps half out of the shell and hangs, then the shell behaves like the nautilus)
- [x] Surface timer: kill a fish or a zombie 3+ blocks deep. The body stays until it reaches the surface (or the bottom with Sink), up to 3 s

## 10. Cubes: test F, N, W, L, and splitting sizes

- [x] Slime, big, medium and small (stretch, slump into a puddle, jelly wobble)
- [x] Magma Cube (folds down in three steps)
- [x] Sulfur Cube (like the slime)

## 11. Odd shapes: test F, N

- [x] Shulker on a floor, a wall and a ceiling (with Physics Bodies on: the shell is knocked over and tumbles as a full box, then breaks like a shulker box when its time is up; off: vanishes instantly, doesn't fall, bursts into the same particles as breaking a shulker box; a dyed shulker uses its own color either way)
- [x] Silverfish
- [x] Endermite
- [x] Rabbit
- [x] Strider (also on lava)

## 12. Should stay vanilla (check nothing changed)

- [x] Ender Dragon
- [x] Wither
- [x] Creaking
- [x] Armor Stand

## 13. Settings screen (needs Mod Menu, already in the dev client)

- [x] *Mods → Ragdoll Deaths → Configure* opens, and every tooltip reads well
- [x] *Water Deaths* shows a single label (e.g. `Water Deaths: Float Up`)
- [x] *Animation Speed* at 50% and 200%
- [x] *Bounce* at 0%, and *Hit Push* at 0%
- [x] *Limb Animation* off: whole bodies still fall, limbs stay still
- [x] Typing in *Always Vanilla Death* (e.g. `zombie`) works after *Done*
- [x] *Reset to Defaults* restores everything
- [ ] *Thrown Riders* appears under Environment with a readable tooltip, and turning it off brings back the vanilla rider death
- [ ] There's no *Explosion Launch* toggle and no *May Keep Falling* list any more

## 14. New in 1.1.0: explosions

Use `/summon creeper ~ ~ ~5 {ExplosionRadius:3}` and wait for it to blow up near a group of mobs, or light TNT beside them. Try a mob right next to the blast and one about 4 blocks away.

- [x] Zombie: thrown far away from the blast in a high arc (about 35 blocks right next to it, about 10 at the edge of the blast), falls over in the air (front or back, depending on which way it faced), lands with a bounce and slides to a stop
- [x] The closer mob flies further than the farther one
- [x] TNT (whose source is gone by the time it explodes) still throws bodies away from it, not toward it
- [x] Cow or horse: thrown and lands on its side, nothing sinks into the ground
- [x] Skeleton: thrown, then comes apart on landing
- [x] A mob next to a wall is stopped by the wall, not pushed through it
- [x] Indoors (under a low ceiling): the body hits the ceiling and drops to the floor, never stuck up against it
- [x] A mob blasted off a ledge lands on the floor below and lies there
- [x] Iron Golem or Ravager: thrown noticeably less far than a zombie at the same distance
- [x] A body still in the air after 3 seconds keeps flying until it lands, then vanishes in its puff of smoke where it lay
- [x] Creeper explosion in water: the water death plays (no launch)

## 15. New in 1.1.0: thrown riders

`/summon skeleton_horse ~ ~ ~ {Passengers:[{id:"minecraft:skeleton"}]}`, `/summon spider ~ ~ ~ {Passengers:[{id:"minecraft:skeleton"}]}`, `/summon chicken ~ ~ ~ {Passengers:[{id:"minecraft:zombie",IsBaby:1b}]}`, `/summon ravager ~ ~ ~ {Passengers:[{id:"minecraft:pillager"}]}`

- [x] Skeleton on a skeleton horse: thrown off away from the hit, legs straighten out of the sitting pose, lands with the fall impact and falls apart
- [x] Spider jockey, chicken jockey and ravager rider: the same, each landing beside its mount
- [x] Kill the rider while its mount is walking or galloping: it is carried forward a little as it falls
- [x] Player on a horse (third person): thrown off and lands
- [x] The mount is not affected and keeps moving
- [ ] Rider in a boat or minecart (changed in 1.2.1): a zombie in a boat and one in a minecart, killed sitting still and while moving: each becomes a body that slumps out of the seat with the vehicle's momentum, with Thrown Riders on or off
- [x] *Thrown Riders* off: riders keep the vanilla death

## 16. New in 1.1.0: uneven ground and culling

- [x] A zombie killed at the bottom of a staircase, hit so it falls up the stairs: it rests tilted up along the steps, head on a higher step, nothing inside the blocks
- [x] A zombie on a slab edge falling toward a lower block: it drapes down over the edge, at most a moderate angle
- [x] A cow killed beside a 1-block step, falling onto its side against it: the body leans up on the step
- [x] A mob killed on flat ground still lies perfectly flat (no tilt)
- [x] A mob killed in mid-hop on flat ground lies flat, not tipped downward
- [x] Ground changed during a fall: summon a zombie 20 blocks up, place blocks under it while it falls. It lands on the new blocks, not the old floor
- [x] A body thrown or pushed to the edge of the screen no longer vanishes early while you look at it (turn the camera so the mob's original spot is just off screen)

## 17. New in 1.1.0: physics bodies

Run the automatic scenes first: `RAGDOLL_SCENES=<names> ./gradlew runClientGameTest -PvisualTests`. Each scene saves numbered screenshots and logs, for every body, whether it came to rest and whether any part ended inside a block (the test fails if one did). `RAGDOLL_DEBUG=1` adds how each blow was read and the physics time per tick. `RAGDOLL_KNEES=1` turns Knees and Elbows on; `RAGDOLL_LIMP=1` turns Fall Reflexes and Leg Kicks off.

| Scene | What must happen |
|---|---|
| `row1` `row2` | A chest hit knocks the body onto its back about 3 blocks away; a Knockback-strength hit about 7. |
| `row3` `row3b` | An arrow snaps the head back; a Punch-strength arrow throws the body about 8 blocks. |
| `row4` | Killed running: pitches forward and skids. |
| `row5` `row6` `row7` `row8` `row8b` | Off a pillar, against a wall, down stairs, against a fence, over a low wall: never inside a block. |
| `row9` `blast` `tnt` | Creeper and TNT throw bodies away; one behind an obsidian wall barely moves. |
| `row10` | Mace smash: driven down, no pop back up. |
| `row12` | Slides far on blue ice, bounces on slime, hangs in cobweb, sinks into powder snow. |
| `row13` | A second body lands on the first and stays on it. |
| `row14` | A hard-hit skeleton shatters; a plain-hit one falls whole; one dropped 8 blocks breaks on landing. |
| `row15` `row16` | A spider flips and curls; a chicken, parrot and bat shot in the air fall and land. |
| `row17` `specials` | Slime and magma cube tumble and keep their shape; snow golem pumpkin rolls off; blaze and breeze rods drop. |
| `plans1` `plans2` `plans3` | Mobs of many different shapes all fall and rest. |
| `pool` `lavapool` `columns` `water` `charred` | Floats in water and lava, drifts, rises fast over soul sand and slowly over magma, burns where lava touched. |
| `gear` | Armor and a held sword follow the body; a living mob beside it looks normal. |

Clips for the mod page: `RAGDOLL_SCENES=showcase RAGDOLL_CLIPS=<names>` films them at 50 frames a second of game time (names in `showcase()`). Two of them check 1.1.1: `shulker` (shulkers tumble as full boxes and break like shulker boxes when their time is up) and `death-camera` (you die and the view follows your body's head).

On 1.21.x run the same scenes with the `legacy/` build, for example `./gradlew -p legacy runClientGameTest -PvisualTests -Pminecraft_version=1.21.8 -Pfabric_api_version=0.136.1+1.21.8 -Pmodmenu_version=15.0.0 -Pcompat=mc1_21_5 "-Pminecraft_range=>=1.21.5 <1.21.9"` (the values for each group are in `build-all.sh`). Fabric has no client test API before 1.21.4: on 1.21.2 and 1.21.3, and on NeoForge and Forge everywhere, `runClient` with `-Dmixin.debug.verbose=true` (already set) lists every mixin applied as the game starts.

By hand, check what the scenes cannot: the sounds (thud, splash, bone clatter), your own death with Death Camera on, another player's death, and a crowd (64 zombies and TNT) for stutter.

## 18. New: riders, armor in lava, blood, settings

The self-test (`./selftest-all.sh`) checks most of these by itself: a skeleton killed on its skeleton horse, a mannequin, a zombie in lava with a netherite helmet, an iron chestplate and an iron sword, the player walking through a cow's body, and a zombie killed above the build limit.

- [x] Skeleton on a skeleton horse, spider jockey, pillager on a ravager, player on a horse: each rider is a physics body that leaves the seat with the mount's momentum, pushed away from the blow, and tumbles off
- [x] A zombie in iron armor holding an iron sword knocked into lava: the armor is burnt only where it was under the lava, the sword is burnt black once its hand went in
- [x] The same with netherite armor and a netherite sword: they keep their look
- [x] Horse armor and a llama carpet in lava burn the same way
- [x] *Push Dead Bodies* (on by default): walk into a resting body and it slides along in front of you; a mob walking into one pushes it too; you walk exactly as without the mod. Off: bodies stay put
- [x] Above the build limit: on a superflat world, `/tp @p ~ ~380 ~` and kill a mob up there, then die yourself: both bodies fall to the ground (they used to freeze, shake and vanish)
- [x] NeoForge 26.2 and 26.3: no warning about the mod at startup
- [x] Settings screen: *Body Lifetime* is in General (one slider, 1 to 60 s, 5 s by default); there is no *Physics Body Lifetime*; a *Beta* section after Physics holds *Blood (Beta)*; *Death Camera* is on after *Reset to Defaults*
- [x] *Body Lifetime* at 2 s, with Physics Bodies on and then off: bodies vanish about 2 s after death both ways
- [x] *Blood (Beta)* off (the default): no blood anywhere
- [x] *Blood (Beta)* on: a zombie hit hard sprays from where it was hit, drips for about two seconds, splatters on a hard landing; a skeleton, iron golem, slime, blaze and mannequin never bleed; nothing bleeds in lava

## 19. New in 1.2.0

The self-test (`./selftest-all.sh`) checks most of this by itself: three arrows in every mob, drawn once it is dead and on the living only with the setting on, a horse with white markings killed in lava, and a zombie with knees and elbows falling onto stone. For a close look, `RAGDOLL_SCENES=knees,arrows,markings ./gradlew runClientGameTest -PvisualTests`.

- [x] Shoot a zombie, a cow and a spider dead: the arrows stay in the bodies, follow the part they are in as the body falls, and go when the body vanishes
- [x] *Stuck Arrows on Bodies* off: no arrows on bodies, and *Stuck Arrows on Living Mobs* has no effect
- [x] *Stuck Arrows on Living Mobs* on: a mob you shot shows its arrows while alive; they drop out one by one, as on players
- [x] Players keep the game's own stuck arrows, with no second set on top
- [x] *Knees and Elbows* is in the Physics section, without "(Beta)", and off after *Reset to Defaults*
- [x] With it on, a zombie, a villager with free arms (a pillager) and a player: knees fold backward only, elbows forward only, never past about 89 degrees and never the wrong way
  - Fixed in 1.2.3: a hard landing (a drop of about 4 blocks) folded a knee or elbow past its stop for a moment, up to about 28 degrees. Now it stays within about 3 degrees of it. The self-test checks the knee zombie every tick from its death, the landing included.
- [x] From every side, at every bend: no gap at a knee or elbow, and no way to see inside a limb. Armor on the limb too
- [x] A skeleton with it on still breaks apart
- [x] A player with arrows in them, with it on: sleeves and trouser legs bend with the limb, and an arrow in a shin or forearm follows it
- [x] On 1.21 and 1.21.1, a zombie's hat stays on its head, and a player's sleeves, jacket and trouser legs stay on their limbs, with or without it
- [x] In lava: a horse with white markings, a villager, a drowned, a stray, a sheep, a slime, a wolf with a collar and a tropical fish all burn on their second skin too, only where lava touched them

## 20. New in 1.2.1

The self-test (`./selftest-all.sh`) checks most of this by itself, with Blood on for its run: a zombie villager in a boat and a drowned in a minecart become bodies, a husk wearing an elytra has its wings carried by its body, a sulfur cube holding a gold block has the block carried (26.2 and 26.3), the skeleton on the stage breaks apart on landing and one killed in the air over the void lets its bones go, blood drops, ground stains, blood on bodies and on a hurt cow are all drawn, and the settings screen opens. It does not look at the pictures: the points below are checked by eye.

**Skeletons**
- [ ] A skeleton hit hard (a sword with Knockback, a sprint hit, an explosion): it breaks apart at once and the bones scatter
- [ ] A skeleton killed gently (`/kill`, poison, a light hit): it falls whole, then breaks apart where it lands
- [ ] A skeleton killed over the void, and one killed in deep water: after about 1.5 seconds its bones come apart where they are, without being thrown, and drift or sink on their own
- [ ] There is no *Skeletons Break Apart* setting

**Boats and minecarts:** see section 15.

**Elytra and sulfur cubes**
- [ ] A player, a zombie and a piglin wearing an elytra, killed from the front, the back and with an explosion: the wings stay on the body's back as it falls, tumbles and lies down. A cape still follows as before
- [ ] 26.2 and 26.3: a sulfur cube that has swallowed a block (give it one, or `item replace entity @e[type=sulfur_cube,limit=1,sort=nearest] armor.body with minecraft:gold_block`), killed: the block turns and falls with the cube and stays inside it. One holding a mob head too

**Blood** (turn it on first)
- [ ] It is named *Blood*, without "(Beta)", in General, off after *Reset to Defaults*; there is no Beta section
- [ ] A zombie hit hard: round red drops spray out from where it was struck, with a little fine mist; drops falling on the ground leave small stains
- [ ] The body drips for a few seconds; once it lies still a pool spreads under the wound, in two or three steps
- [ ] A hard landing (a fall, an explosion) splatters drops and leaves a stain where it hit
- [ ] Stains lie flat on the block, do not flicker where they overlap, and fade away after about half a minute; none form on water or lava, and none float in the air
- [ ] The dead body has blood on its skin around the wound and in a few other places; it goes into lava and burns over the blood
- [ ] Living mobs: hit a cow, a villager and a zombie a few times without killing them. Blood shows on them, more as their health drops (below three quarters, half and a quarter), and goes when they heal. Several of the same mob do not all look alike. The blood they had stays when they die
- [ ] A skeleton, an iron golem, a slime, a blaze, an allay and a mannequin never bleed, alive or dead; nothing bleeds in lava
- [ ] Blood off: no drops, stains or blood on any mob, alive or dead

**Settings screen**
- [ ] The layout, two to a row: General (Ragdoll Deaths, Player Ragdolls / Body Lifetime, Animation Speed / Max Distance, Max Bodies / Hide Death Tint, Blood / Stuck Arrows on Bodies, Stuck Arrows on Living Mobs), Physics (Physics Bodies, Physics Quality / Knees and Elbows, Impact Sounds / Impact Dust, Push Dead Bodies / Death Camera, Death Camera Distance / Death Camera Rotation, Player Body Until Respawn), Motion (Hit Push, Fall Reflexes / Explosion Throw, Bounce / Limb Animation, Leg Kicks), Environment (Water Deaths, Sink in Lava / Fall Impact, Thrown Riders), then Always Vanilla Death full width, then Reset to Defaults and Done
- [ ] No *Max Physics Bodies*, *Dying Muscles* or *Skeletons Break Apart*; *Death Camera Circling* reads *Death Camera Rotation*
- [ ] *Max Bodies* at 4: kill ten mobs at once; at most four bodies, the rest the vanilla death
- [ ] A settings file from 1.2.0 (with `maxBodies`, `muscleSeconds` and `skeletonsBreak` in it) loads with its other settings kept, and those three are gone from the file after *Done*
- [ ] Bodies go limp at once: no bracing or reaching after death, but Fall Reflexes and Leg Kicks still work
- [ ] Switch the game to each of the 25 languages: every setting has a name and tooltip, nothing overflows its button

## 21. New in 1.2.2

The ragdolls moved into Frostfleee Library Modules, nested inside the Ragdoll Deaths jar. The self-test (`./selftest-all.sh`) runs everything above through the library, on every loader and game version; it does not look at the pictures, and it does not install the release jars in a real game.

- [ ] Each release jar on its own in a fresh `mods` folder (with Fabric API on Fabric and Quilt): the game starts, Mod Menu (Fabric, Quilt) or the mods list (NeoForge, Forge) shows Ragdoll Deaths with Frostfleee Library Modules under it, and a killed zombie becomes a body
- [ ] Ragdoll Deaths and Ragdoll Stuff installed together, in single player: one body per death, never two; the settings of Ragdoll Deaths (Blood, Stuck Arrows) still show on the bodies Ragdoll Stuff runs
- [ ] An old `config/ragdolldeaths.json` from 1.2.1 loads with its settings kept

## 22. New in 1.0.0

The first version of the library. Everything in sections 1 to 21 is the client death ragdolls, now in the library; its self-test runs them on every loader and game version.

- [ ] The library is never shipped on its own (each mod carries it inside); Mod Menu lists it under Ragdoll Deaths and under Ragdoll Stuff, not as a mod of its own
- [ ] On a dedicated server (NeoForge, Forge, Fabric): the library loads without errors on the server side
- [ ] See Ragdoll Deaths' TESTING.md, "New in 1.2.2" (section 22): with Ragdoll Stuff, the corpses follow Ragdoll Deaths' settings: knees and elbows with no gap at the waist, skeletons coming apart, strengths, lifetime, a dedicated server's own `config/ragdolldeaths.json`. Unit tests: `RigKneesTest`, `CarryOverTest`
- [ ] See Ragdoll Deaths' TESTING.md, "New in 1.2.2": lying bodies thrown by TNT and wind charges, pushed by pistons and carried by currents; legs that never pass through each other; an elytra's wings that stop at walls; and the body interactions (hold from as far as the reach goes, the scroll wheel, push while holding, the arm swing, the outline in third person, the guide)

## 23. New in 1.0.1

Resource packs made for Entity Model Features (GitHub issue 9 of Ragdoll Deaths): `EMF=1 ./selftest-all.sh fabric 26.2-26.3` runs the self-test with EMF, ETF, Fresh Animations and AL's packs and fails on any part of a pack-model body drawn away from its physics. Dismemberment: the self-test turns it on, kills a zombie and a cow at step 313 and needs each to lose five parts, every cut bleeding (`dismemberment cuts off heads and limbs`). Neither looks at the pictures:

- [ ] With Fresh Animations on Fabric 26.3: a creeper, a pig, a cow, a wolf and an enderman each fall in one piece looking like the pack's model, legs below the body, the head moving as the head
- [ ] Dismemberment and Blood on: the head, arms and legs of a zombie, a cow and a player come off, lie loose until the body goes, and bleed from both sides of each cut
- [ ] Dismemberment with Knees and Elbows: a whole limb comes off in one piece; a skeleton, a snow golem and a blaze still come apart their own way

Repeated parts' own skins (`SkinBands`): the self-test needs the cut cow's skin stacked once per leg (4 bands or more), the other three bands bleeding their own way, and the bands drawn (`each repeated limb has its own blood`). It does not look at them:

- [ ] Blood on: a dead cow's, a spider's and a horse's legs each show their own blood, not the same splotches on every leg
- [ ] A cow that dies with one leg in lava: only that leg is burnt
- [ ] Nothing drawn wrong: a living cow and a spider next to the bodies look normal, a dead spider's eyes stay on its head, a dead villager's clothes and a dead horse's markings sit where they should, and a charged creeper's swirl still covers it
- [ ] The same with Knees and Elbows on (each leg's two halves share its skin), and on a 1.21.1 and a 1.21.4 jar (they find the skin's draw another way)

The 1.2.2 leftovers. Knees while landing: `KneeLandingTest`, and the self-test's knee zombie every tick until it rests. Living ragdolls in a narrow bubble column: `LimpBubbleShaftTest`. Pistons and the time limit are covered by the self-test's piston pushes and its 20-body kill. By hand:

- [ ] Knees and Elbows on: drop zombies and players from 4 to 10 blocks; no knee or elbow bends backwards or past its stop as they land, and they still flop naturally
- [ ] Kill 60 mobs at once in a busy spot: none of the bodies vanishes before its lifetime (or before Max Active Ragdolls makes room); the game stays smooth enough
- [ ] A row of pistons firing into bodies lying in front of them: each body is pushed clear, none is left in the piston's head
- [ ] With Ragdoll Stuff: go limp (R) in a soul sand bubble column one block wide, as a zombie and as a player: the body rises

Hard landings (`PhysicsWorld.unbury`). The probe `RAGDOLL_FALL=1 ./selftest-all.sh fabric 26.1.x` (`FallTest`) drops 80 mobs about 55 blocks onto rough stone and follows every body each tick; its `FALL RESULT` line must say 0 had a part inside a block (before the fix 8 of 38 did, for up to 4 ticks). The self-test's 140-step report fails on any part inside a block. Limbs that come off (`Dismemberment.cut`): their own knee or elbow damped 20, and spin drag 6; the self-test's steady-limbs limit (70 degrees a tick) covers them, and was the check that found them whipping and rolling. By hand:

- [ ] Drop zombies, skeletons, horses and endermen from 60 blocks onto stone, stairs and a hillside: no arm, leg or head is seen inside the ground as they land, and the bodies still land and flop naturally
- [ ] Dismemberment on, with and without Knees and Elbows: cut-off limbs flop and come to rest within a second; none spins, whips or rolls away

Fabric API inside the Fabric and Quilt jars, the modules made for each game version (the library's `nested-fabric-api.gradle`). The Quilt runs of the self-test have no Fabric API or Mod Menu, only the modules the jar carries for that game version, on the newest (`./selftest-all.sh quilt`) and the oldest (`EDGES=1 ./selftest-all.sh quilt edge`) version of each group; they need the mod's own translations loaded (`own translations loaded`) and blood drawn.

- [ ] Each Fabric and each Quilt release jar alone in a fresh `mods` folder, no Fabric API: the game starts, the settings (with Mod Menu added) show their names, not keys, and a killed zombie bleeds drops and stains
- [ ] The same on the oldest game version each jar covers (1.21, 1.21.2, 1.21.5, 1.21.9, 26.1, 26.2)
- [ ] With the newest Fabric API for that game version next to it, on Fabric and on Quilt: the same, and the log shows no module refused or loaded twice
- [ ] Quilt 1.21 with the Quilted Fabric API (11.0.0-alpha.3) next to it: the game starts and bodies bleed

Burning corpses (`CorpseFire`). The self-test's corpse fire check covers water, fire, lava and a player who dies burning. By hand:

- [ ] A zombie killed by fire keeps burning on the ground; walking it into water (or rain) puts it out with a hiss
- [ ] A body pushed into lava or onto a fire block catches fire
- [ ] Die burning in lava's edge as a player: your body keeps burning while you watch it

Loose parts and outlines. `LoosePartsTest`: holding or shoving one part of a body whose joints all came apart moves no other part (a whole body still comes along). The self-test needs the dismembered zombie and cow to have no hinges with Knees and Elbows on, and a point behind the camera left off the screen. By hand:

- [ ] Hold a skeleton's bone, a blaze rod, a breeze piece and a cut-off arm, swing round, then push one: no other part moves
- [ ] Look at one loose part with the others behind you (1.21.9 and later): no outlines float in the sky

Bodies hit hard (`PhysicsWorld.projectSwing`). `BlastSettleTest` throws 600 lying zombies, cows and skeletons each with a blast: no zombie or cow may end with a limb folded past its stop. The self-test fails when one body keeps shaking, or on more than eight jolts in a game (limbs of one body jolting in one tick, as on landing, count once), and its result says how many there were. By hand:

- [ ] Blow up lying zombies, skeletons and cows with TNT, ten or more at a time, several times: every body goes still within a few seconds, no leg stays folded through its body, and none jumps or climbs a wall as a leg swings back out (a whole skeleton balanced on its head may still swing a leg now and then)

## Reporting

One line per problem is enough:

```
Mob - situation - what looks wrong
e.g.  Llama - S - neck bends backward into the body
      Bee - Air - wings keep flapping after landing
      Zombie - F - looks good
```
