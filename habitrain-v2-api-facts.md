# habitrain_core 2.0.25 — v2 role extension API: verified facts

Sources: `E:\yuanma\habitrain_core-2.0.25.jar` (authoritative), `E:\yuanma\xiaoyu\libs\star_rail_express-4.3.0.jar`, doc package `E:\yuanma\哈比列车角色接口v2接入包-2.0.25\`.
Tooling: `E:\桌面\整合包\java21\bin\javap.exe -p -c` (and `-v` for string recipes).

---

## Q1 — `roleFactory` semantics in `ManagedSRERole.compile(RoleDefinition)`

**Answer: the factory result is NOT returned untouched. Core still runs `applyCommonProfiles(role, def)` on it.** It is only partial, though: presentation / inventory / economy / relations / book / `maxSprintTime` / `canSeeTime` from the definition are *not* applied on the factory path.

Exact bytecode of `public static SRERole compile(RoleDefinition)`:

```
 0: aload_0
 1: invokevirtual RoleDefinition.roleFactory:()LRoleDefinition$RoleFactory;
 4: ifnull        100                       // factory == null -> from(def)
 7: aload_0
 8: invokevirtual RoleDefinition.roleFactory:()...
11: aload_0
12: invokeinterface RoleDefinition$RoleFactory.create:(LRoleDefinition;)Lio/wifi/starrailexpress/api/SRERole;
17: astore_1
18: aload_1
19: ifnonnull     42
22: new           java/lang/IllegalStateException
...
33: invokedynamic #0:makeConcatWithConstants:(Ljava/lang/String;)Ljava/lang/String;   // recipe: "RoleFactory returned null for \u0001"
38: invokespecial IllegalStateException."<init>":(Ljava/lang/String;)V
41: athrow
42: aload_1
43: invokevirtual SRERole.identifier:()Lnet/minecraft/class_2960;
46: ifnull        66
49: aload_0
50: invokevirtual RoleDefinition.key:()LRoleKey;
53: invokevirtual RoleKey.location:()Lnet/minecraft/class_2960;
56: aload_1
57: invokevirtual SRERole.identifier:()Lnet/minecraft/class_2960;
60: invokevirtual ResourceLocation.equals:(Ljava/lang/Object;)Z
63: ifne          93
66: new           java/lang/IllegalStateException
70: aload_1
71: invokevirtual SRERole.identifier:()...
77: aload_0
78: invokevirtual RoleDefinition.key:()...
84: invokedynamic #1:makeConcatWithConstants   // "RoleFactory returned id \u0001 but definition requires \u0001"
89: invokespecial IllegalStateException."<init>":(Ljava/lang/String;)V
92: athrow
93: aload_1
94: aload_0
95: invokestatic  ManagedSRERole.applyCommonProfiles:(LSRERole;LRoleDefinition;)V   <-- profiles ARE applied
98: aload_1
99: areturn
100: aload_0
101: invokestatic  ManagedSRERole.from:(LRoleDefinition;)LManagedSRERole;
104: areturn
```

String recipes from `javap -v` `BootstrapMethods`:
- `#0 -> "RoleFactory returned null for \u0001"`
- `#1 -> "RoleFactory returned id \u0001 but definition requires \u0001"`

**Factory returns null** → `IllegalStateException` with message `RoleFactory returned null for <RoleKey.toString()>` (RoleKey.toString() == the ResourceLocation string, e.g. `xiaoyu:changhong_xian`).
**Factory returns a role whose `identifier()` is null or != `key().location()`** → `IllegalStateException`: `RoleFactory returned id <identifier> but definition requires <key>` (note: `String.valueOf(null)` → `"null"`).

**What `private static applyCommonProfiles(SRERole, RoleDefinition)` actually does** (full bytecode read; it only ever calls setters on the passed role, conditionally):

| source profile | applied? | setter calls |
|---|---|---|
| `compatibility.componentKey()` | if non-null | `setComponentKey(ComponentKey)` |
| `compatibility.canSeeCoin()` | if true | `setCanSeeCoin(true)` |
| `compatibility.canPickUpRevolver()` | if true | `setCanPickUpRevolver(true)` |
| `compatibility.canBeRandomed()` | if true | `setCanBeRandomedByOtherRoles(true)` |
| `compatibility.otherModeRole()` | if true | `setOtherModeRole(true)` |
| `compatibility.specialMapRole()` | if non-null **and != `SpecialMapRoleMap.ALL`** | `setSpecialMapRole(v)` |
| `compatibility.hiddenForRotation()` | if true | `setHiddenForRoleRotation(true)` |
| `compatibility.occupiedRoleCount()` | if != 1 | `setOccupiedRoleCount(v)` |
| `faction.neutralExplicit()` | if true | `setNeutrals(faction.neutral())` |
| `faction.vigilanteTeamExplicit()` | if true | `setVigilanteTeam(faction.vigilanteTeam())` |
| `faction.neutralForKillerExplicit()` | if true | `setNeutralForKiller(...)` |
| `faction.neutralForInnocentExplicit()` | if true | `setNeutralForInnocent(...)` |
| `faction.mafiaTeamExplicit()` | if true | `setMafiaTeam(...)` |
| `visibility` (if non-null) | always 3 setters | `setCanUseInstinct`, `setInstinctNightVision`, `setCanSeeTeammateKillerRole` |
| `spawn` | always 4 setters | `setDefaultMax(defaultMaxCount)`, `setDefaultEnableChance(defaultEnableChance)`, `setDefaultEnableNeededPlayerCount(...)`, `setDefaultEnableMaxPlayerCount(...)` |

Note the **explicit-flag gating**: for faction, Core only writes when the `*Explicit()` flag is true — so a declarative `vigilanteTeam(true)` is applied, but the absence of a value never clears an existing `true`.

**NOT applied by `applyCommonProfiles`, and therefore NOT applied at all on the factory path:** `presentation` (color/mood/nameKey/descriptionKey/simpleDescriptionKey/objectivesKey/icon), `inventory.defaultItems`, `economy.shopEntries`/`live`, `relations`, `skills`, `book`, `maxSprintTime`, `canSeeTime`.
Those are only passed into the private `ManagedSRERole` constructor in the `from(def)` path (bytecode `from` bci 25–134). Cross-check: no core class contains `setDefaultItems`, `setShopEntries`, or `setNameKey`; the only post-compile writes to a role object are `setColor`/`setMoodType` inside `RoleRuntimeOverlayApplier` / `RoleBaselineStore`.

Consequence for the migration: with `roleFactory(...)` you must reproduce presentation, `getDefaultItems()`, `getShopEntries()`, `maxSprintTime`, `canSeeTime` yourself in the factory-produced `SRERole` (exactly what the current `EggRole` does) — and declared `relations` are dropped (see Q5-adjacent note below).

**Declared `relations` on the factory path are dropped.** `RoleExtensionRegistry.activeRelationLinks()` builds relation links only from roles that are `instanceof ManagedSRERole`:
```
42: aload_3
43: instanceof    com/habitrain/core/role/extension/ManagedSRERole
46: ifeq          94
...
57: invokevirtual ManagedSRERole.relationProfile:()LRoleRelationProfile;
60: ifnull        94
```
A factory-produced `EggRole` is not a `ManagedSRERole`, so `RoleRuntimeOverlayApplier`'s `linkRelations` ("Failed to link ADD/REPLACE relations for {}") never receives its `RoleRelationProfile`. Declared **skills** are unaffected (see Q4).

---

## Q2 — Does the ADD path call `TMMRoles.registerRole(SRERole)`? **Yes.**

Chain: `RoleExtensionEntrypoint.register(registrar)` → `ScopedRoleExtensionRegistrar.add(def)` → `ProviderRegistrationTransaction.add(def)` → compile + stage → `commit()` → `RoleExtensionRegistry.registerAdd(SRERole, RoleDefinition)` → `TMMRoles.registerRole(SRERole)` → then `RoleExtensionServiceImpl` calls `registerDeclaredSkills()`.

Evidence, `RoleExtensionRegistry.registerAdd`:
```
 76: aload_1
 77: invokestatic  #229  // Method io/wifi/starrailexpress/api/TMMRoles.registerRole:(Lio/wifi/starrailexpress/api/SRERole;)Lio/wifi/starrailexpress/api/SRERole;
 80: pop
 81: aload_0
 82: iconst_1
 83: putfield      #231  // Field tmmAccessible:Z
 86: getstatic     #138  // Field LOGGER:Lorg/slf4j/Logger;
 89: ldc           #233  // String Registered ADD role {}
```

`RoleExtensionRegistry.add(RoleDefinition)` (the non-transactional overload) does the same at bci 113, with the same `"Registered ADD role {}"` log; it also validates first:
- `IllegalStateException("Role extension registry is frozen")` if frozen
- `IllegalArgumentException("ADD role already registered: <id>")`
- `IllegalArgumentException("Role id already exists in TMMRoles: <id>")` (guard: `TMMRoles.getRole(id) != null`)

`ProviderRegistrationTransaction` staging/commit:
- `add(def)` bci 96: `ManagedSRERole.compile(def)` → stored in `stagedAddRoles`
- `commit()` bci 293: `RoleExtensionRegistry.registerAdd(SRERole, RoleDefinition)`
- `rollback()` bci 812: `RoleExtensionRegistry.restoreTransactionSnapshot(snapshot)`

⇒ **Do not call `TMMRoles.registerRole()` yourself.** For `xiaoyu:changhong_xian` the registry must not already contain it (the old direct call must be deleted, otherwise `add()` throws `Role id already exists in TMMRoles`).

---

## Q3 — `com.habitrain.core.api.role.v2.RoleKey` (exact public API)

```java
import com.habitrain.core.api.role.v2.RoleKey;
import net.minecraft.resources.ResourceLocation;   // Yarn: net.minecraft.class_2960

public final class RoleKey extends java.lang.Record {
    public RoleKey(ResourceLocation location);            // Objects.requireNonNull(location)
    public static RoleKey of(String namespace, String path);
    public static RoleKey of(ResourceLocation location);
    public static RoleKey tryParse(String text);          // null-safe; returns null on failure
    public String namespace();                            // location.getNamespace()
    public String path();                                 // location.getPath()
    public ResourceLocation location();
    public String toString();                             // location.toString()
    public final int hashCode();
    public final boolean equals(Object);
}
```

Behaviour (bytecode-verified):
- `of(String,String)`: `requireNonNull` on both; `trim().toLowerCase(Locale.ROOT)` on both; if either is empty → `IllegalArgumentException("namespace and path must not be blank")`; then `ResourceLocation.fromNamespaceAndPath(ns, path)` (`class_2960.method_60655`).
- `of(ResourceLocation)`: plain wrap, no validation.
- `tryParse(String)`: returns `null` if text is null or `isBlank()`; else `ResourceLocation.tryParse(text.trim().toLowerCase(Locale.ROOT))`, `null` if unparseable.
- `toString()` == `location.toString()`.

For your case: `RoleKey.of("xiaoyu", "changhong_xian")` or `RoleKey.of(ResourceLocation.fromNamespaceAndPath("xiaoyu", "changhong_xian"))`. The namespace must match the Fabric mod id, and `RoleExtensionRegistry.validateNamespace` is enforced on ADD (new role ids must belong to the provider).

---

## Q4 — skills

### `RoleSkillSpec` (exact public API)
```java
package com.habitrain.core.api.role.v2.skill;
public final class RoleSkillSpec extends java.lang.Record {
    public RoleSkillSpec(ResourceLocation id, io.wifi.starrailexpress.api.RoleSkill.Definition definition);
    public static RoleSkillSpec of(ResourceLocation id);                  // definition == null
    public static RoleSkillSpec of(io.wifi.starrailexpress.api.RoleSkill.Definition definition);
    public ResourceLocation id();
    public io.wifi.starrailexpress.api.RoleSkill.Definition definition();
    public final String toString(); public final int hashCode(); public final boolean equals(Object);
}
```
Verified validation in the canonical constructor: `Objects.requireNonNull(id, "id")`; if `definition != null && definition.id() != null && !id.equals(definition.id())` → `IllegalArgumentException`; `of(Definition)` requires non-null and `definition.id() != null` else `IllegalArgumentException("RoleSkill.Definition must carry an id")`, and sets `id = definition.id()`.

**Yes — it wraps a real `io.wifi.starrailexpress.api.RoleSkill.Definition`** (field type is `Lio/wifi/starrailexpress/api/RoleSkill$Definition;`). Real SRE signature (from `star_rail_express-4.3.0.jar`):
```java
public final class io.wifi.starrailexpress.api.RoleSkill$Definition extends java.lang.Record {
  public static RoleSkill.Builder builder(ResourceLocation id, String nameKey, RoleSkill.Handler handler);
  public ResourceLocation id(); public String nameKey(); public int cooldownTicks(); public int maxCharges();
  public boolean continuous(); public int holdIntervalTicks(); public boolean noCastCCA();
  public RoleSkill.AnnounceInfo announceInfo(); public boolean toggleable(); public boolean shifted();
  public boolean modeSwitch(); public boolean showOnHud(); public boolean withTarget();
  public RoleSkill.Handler handler();
}
```
`RoleSkill.Definition.builder(...)` is the documented entry point; `RoleSkill.skill(ResourceLocation, String, Handler)` is a shorthand for `Definition.builder(...)`.

### How a declared skill reaches SRE
`RoleExtensionRegistry.registerDeclaredSkills()` (called from `freeze()` bci 13 and from `RoleExtensionServiceImpl.loadProviders()` bci 189):
```
 4: invokevirtual compileReplacements:()V
 5: invokevirtual canTouchTmmRoles:()Z      ; if false -> return
13: getfield managedRoles ; iterate values -> SRERole role
47: getfield addedDefinitions ; .get(role.identifier()) -> RoleDefinition def
63: aload_3 ; ifnull 81
67: role.identifier()
72: def.skills()
75: invokestatic registerSkills:(Lnet/minecraft/class_2960;Ljava/util/List;)V
81: role instanceof ManagedSRERole ? registerSkills(id, ((ManagedSRERole)role).skills()) : skip
... then same for compiledReplacements
```
So a definition's `skills()` are registered for **both** the declarative and the factory path (the factory path is covered by the `addedDefinitions` branch).

`private static registerSkills(ResourceLocation, List<RoleSkillSpec>)`:
```
 9: List.isEmpty()  -> return
18: list.stream()
24: invokedynamic #14 -> RoleSkillSpec.definition()      (map)
34: invokedynamic #15 -> java.util.Objects::nonNull      (filter)
44: invokedynamic #16 -> array ctor (lambda$registerSkills$3)
49: Stream.toArray(IntFunction)
54: checkcast "[Lio/wifi/starrailexpress/api/RoleSkill$Definition;"
58: arraylength ; if == 0 -> return
64: aload_0
66: invokestatic io/wifi/starrailexpress/api/RoleSkill.register:(Lnet/minecraft/class_2960;[Lio/wifi/starrailexpress/api/RoleSkill$Definition;)V
```

**Replace vs append — it is a whole-list REPLACE**, because SRE's target method is:
```java
// io.wifi.starrailexpress.api.RoleSkill  (SRE 4.3.0)
public static void register(ResourceLocation role, RoleSkill.Definition... skills) {
    // ...
    UNIFIED_SKILLS.put(role, List.copyOf(list));   // bci 42-55: getstatic UNIFIED_SKILLS; Map.put(id, List.copyOf(...))
    // then SKILL_REGISTRY.put(def.id(), new SkillEntry(def.id(), role, def.nameKey())) per definition
}
public static void register(SRERole role, RoleSkill.Definition... skills) { register(role.identifier(), skills); }
```
It also calls `validateUniqueIds(role, list)` first, and throws `IllegalArgumentException("Role and at least one skill definition are required")` if the list is null or empty.

**⇒ Declare ALL skills for the role in one call** (`.skill(a).skill(b)` or `.skills(a, b)` on the `RoleDefinition`). Two further hard consequences:

1. `RoleSkillSpec.of(ResourceLocation)` (no definition) is filtered out by `Objects::nonNull` and registers nothing — it is identity-only, for patch matching.
2. Because `registerDeclaredSkills()` runs **again during the first `freeze()`** (server start, see Q7), any *direct* `RoleSkill.register(yourRole, ...)` you keep will be **overwritten** by the declared list at server start if (and only if) the definition declares ≥1 skill. Remove the direct SRE `RoleSkill.register(role, ...)` call and declare both skills on the `RoleDefinition`.

---

## Q5 — v2 `RoleStateApi` vs SRE `RoleData` / `setRoleData(...)`

**Answer: they COEXIST; `RoleStateSpec`/`RoleStateApi` does NOT replace SRE `RoleData`. Core never reads, writes, or clears `roleDataFunc`.**

Evidence — exhaustive binary scan of all 1298 classes in `habitrain_core-2.0.25.jar` (extracted, ASCII scan of every `.class` constant pool), case-insensitive search for `roledata`:
```
case-insensitive 'roledata' hits: 0
```
(288/1298 classes do reference `io/wifi/starrailexpress` generally, so the scan is meaningful.) There is no `setRoleData`, no `getRoleDataFunc`, no `io/wifi/starrailexpress/api/data/RoleData` descriptor anywhere in Core.

`RoleStateApi` is a separate keyed-slot store:
```java
package com.habitrain.core.api.role.v2.state;
public interface RoleStateApi {
  static RoleStateApi instance();
  <T> RoleStateSpec<T> spec(RoleStateKey<T> key);
  Collection<RoleStateSpec<?>> specs();
  List<RoleStateSpec<?>> specsFor(RoleKey role);
  <T> T get(RoleStateKey<T>, ServerPlayer);
  <T> T get(RoleStateKey<T>, UUID);
  <T> T get(RoleStateKey<T>, UUID, ResourceLocation worldKey);
  <T> T getOrNull(RoleStateKey<T>, ServerPlayer);
  <T> T getOrNull(RoleStateKey<T>, UUID);
  <T> T getOrNull(RoleStateKey<T>, UUID, ResourceLocation worldKey);
  <T> void set(RoleStateKey<T>, ServerPlayer, T);
  <T> void set(RoleStateKey<T>, UUID, T);
  <T> void set(RoleStateKey<T>, UUID, ResourceLocation worldKey, T);
  void reset(UUID, RoleKey, ResetCause);
  default void reset(ServerPlayer, RoleKey, ResetCause);
  void freeze();
  boolean isFrozen();
}
```
`com.habitrain.core.role.state.RoleStateServiceImpl` stores everything in `Map<StorageKey, ManagedDeclaration<RoleStateSpec<?>>>` + `RoleStateStore` (`CcaRoleStateStore`) + `RoleStateSyncService`; it contains **zero** SRE-`RoleData` references.

### ⚠ Critical migration finding: SRE `RoleData` requires `roleDataFunc` to be non-null
SRE resolves your `ChanghongXianRoleData` purely from the role object:
```java
// io.wifi.starrailexpress.cca.SRERoleDataPlayerComponent (SRE 4.3.0), field `public RoleData roleData;`
33: getfield  playerRole:Lio/wifi/starrailexpress/api/SRERole;
36: invokevirtual SRERole.getRoleDataFunc:()Ljava/util/function/Function;
39: astore_2
40: new RoleDataContext(player, playerRole, ...)
57/62: if (func != null) roleData = (RoleData) func.apply(ctx);
```
and `SRERole`'s constructor sets `roleDataFunc = null` (bci 115-117 `putfield #150`). `ManagedSRERole` **never calls `setRoleData`** (its only ctor args are id/color/innocent/canUseKiller/mood/sprint/canSeeTime/items/shop/live/relations/skills/book/5 string keys).

⇒ If you register `xiaoyu:changhong_xian` through the purely declarative path (no `roleFactory`), the produced `ManagedSRERole` has `roleDataFunc == null` and `RoleData.getNullable(ChanghongXianRoleData.class, player)` will return **null** — the role's SRE RoleData silently stops working. To keep it, use `roleFactory(def -> new ChanghongXianRole(...))` and call `setRoleData(ChanghongXianRoleData::new)` inside the factory constructor/creation. Core will not overwrite it (`applyCommonProfiles` does not touch `roleDataFunc`, and no core class references RoleData at all).

Remaining SRE RoleData API (available unchanged):
```java
public interface io.wifi.starrailexpress.api.data.RoleData {
  static RoleData getNullable(Player player);
  static <T extends RoleData> Optional<T> getOptional(Class<T> type, Player player);
  static <T extends RoleData> T getNullable(Class<T> type, Player player);
  static <T extends RoleData> T getOrCreate(Class<T> type, Player player);
  static <T extends RoleData> T create(Class<T> type, Player player);
  static Optional<RoleData> getOptional(Player player);
  Player getPlayer(); default boolean shouldSyncWith(ServerPlayer);
  ...
}
```
(the concrete impl is `io.wifi.starrailexpress.api.impl.SimpleRoleData`, not `api.data.SimpleRoleData`).

The docs never mention SRE `RoleData` at all — `04-state.md` only describes the independent `RoleStateApi` (scopes `PLAYER`/`WORLD`/`ROUND`, `Persistence`, `SyncPolicy`, `resetOn`).

---

## Q6 — entrypoint wiring

### fabric.mod.json keys (literal, verified in core's own metadata and bytecode)
```json
"entrypoints": {
  "habitrain:role_extensions":        ["com.example.roles.ExampleRoleProvider"],
  "habitrain:role_client_extensions": ["com.example.roles.client.ExampleRoleClientProvider"]
}
```
Core's own `fabric.mod.json` (inside `habitrain_core-2.0.25.jar`) declares exactly:
`"habitrain:role_extensions":["com.habitrain.core.role.extension.CoreRoleExtensionProvider"]`, `"habitrain:role_client_extensions":[]`.
Also add `"habitrain_core": ">=2.0.25"` and `"starrailexpress": "~4.3.0"` to `depends` (docs `01-setup-and-registration.md:52-59`).

### Common side — exact interface
```java
package com.habitrain.core.api.role.v2;
public interface RoleExtensionEntrypoint {
    void register(RoleExtensionRegistrar registrar);
    default boolean requiresClient() { return false; }   // default method present
}
```
`RoleExtensionRegistrar` (all of it):
```java
public interface RoleExtensionRegistrar {
  SRERole add(RoleDefinition definition);
  void modify(RolePatch patch);
  void replace(RoleReplacement replacement);
  void alias(RoleAlias alias);
  void hooks(RoleKey role, RoleHooks hooks);
  default void hooks(RoleKey role, RoleScope scope, RoleHooks hooks);
  <T> RoleStateKey<T> state(RoleStateSpec<T> spec);
  RoleActionSpec action(RoleActionSpec spec);
  RoleVoicePolicy voice(RoleVoicePolicy policy);
  RoleChatPolicy chat(RoleChatPolicy policy);
}
```
Implementation handed to you is `com.habitrain.core.role.extension.ScopedRoleExtensionRegistrar` (public final, package-private ctor) backed by `ProviderRegistrationTransaction`.

### Client side — exact interface
```java
package com.habitrain.core.api.role.v2.client;
public interface RoleClientExtensionEntrypoint {
    void register(RoleClientExtensionRegistrar registrar);
}   // note: NO requiresClient() here
```
`RoleClientExtensionRegistrar`: `hud(RoleHudSpec)`, `instinct(RoleInstinctRule)`, `skin(RoleSkinSpec)`, `nameRender(RoleNameRenderRule)`, `hudWidget(ResourceLocation, String entryKey, RoleKey, RoleHudWidget)`, `default hudWidget(RoleKey, RoleHudWidget)`, `screen(RoleScreenSpec)`, plus read-only accessors `huds()`, `hudsFor(RoleKey)`, `instincts()`, `instinctsFor(RoleKey)`, `skins()`, `skinsFor(RoleKey)`, `nameRenders()`, `nameRendersFor(RoleKey)`, `hudWidgetsFor(RoleKey)`, `screens()`, `screensFor(RoleKey)`.

### How Core discovers them (exact bytecode)
`com.habitrain.core.role.extension.RoleExtensionServiceImpl.loadProviders()`:
```
44: invokestatic  FabricLoader.getInstance:()Lnet/fabricmc/loader/api/FabricLoader;
45: ldc           #15   // String habitrain:role_extensions
46: ldc           #63   // class com/habitrain/core/api/role/v2/RoleExtensionEntrypoint
47: invokeinterface FabricLoader.getEntrypointContainers:(Ljava/lang/String;Ljava/lang/Class;)Ljava/util/List;
...
88: RoleExtensionRegistry.INSTANCE.begin(providerId from EntrypointContainer.getProvider().getMetadata().getId())
99: new ScopedRoleExtensionRegistrar(transaction)
119: ((RoleExtensionEntrypoint) container.getEntrypoint()).register(registrar)
128: transaction.setRequiresClient(entrypoint.requiresClient())
138: transaction.commit()
148: transaction.rollback()      // on Throwable
154: "Role extension provider {} entrypoint {} failed and was rolled back"
189: RoleExtensionRegistry.registerDeclaredSkills()
```
`com.habitrain.core.role.client.RoleClientExtensionRegistry.loadProviders()`:
```
33: ldc           #24   // String habitrain:role_client_extensions
35: ldc           #119  // class com/habitrain/core/api/role/v2/client/RoleClientExtensionEntrypoint
37: FabricLoader.getEntrypointContainers(...)
88: new ScopedRoleClientExtensionRegistrar(providerId, this)
106: entrypoint.register(scopedRegistrar)
113: scopedRegistrar.commit()
```
Both are additionally guarded: `if (!CoreLifecycleScope.isActive()) { warn "…loadProviders() ignored: only habitrain_core bootstrap may load providers"; return; }`. `CoreLifecycleScope` only accepts callers whose set is `{HabiTrainCore, LifecycleEventsRegistrar, RoleExtensionLifecycleHandler, HabiTrainCoreClient, RoleClientExtensionHooks}` and whose code source equals Core's own jar — so a mod cannot self-trigger loading.

Provider classes must have a public no-arg constructor (docs `01-setup-and-registration.md:68`); do **not** do work in the constructor or a static initializer.

---

## Q7 — registration timing

### Verified sequence
1. **Common, `ModInitializer` phase:** `com.habitrain.core.HabiTrainCore.onInitialize()` (habitrain_core's `"main"` entrypoint):
   - bci 61-64 `RoleExtensionConfigService.INSTANCE.load()`
   - bci 101 `RoleExtensionRegistry.init()` (only logs `"RoleExtensionRegistry initialized"` — no freeze)
   - bci 104-109 `CoreLifecycleScope.run(lambda$onInitialize$0)` → bci 257 `RoleExtensionApi.instance().loadProviders()`
   → inside that call, **every `habitrain:role_extensions` provider's `register(registrar)` runs**, each wrapped in its own begin/commit transaction, and each `add()` → `ProviderRegistrationTransaction.commit()` → `RoleExtensionRegistry.registerAdd()` → **`TMMRoles.registerRole()` immediately**.
   - After all providers: `registerDeclaredSkills()`.
2. **Common freeze at `SERVER_STARTED`:** `com.habitrain.core.LifecycleEventsRegistrar.init()`:
   ```
   17: getstatic ServerLifecycleEvents.SERVER_STARTED
   18: invokedynamic #0:onServerStarted  -> BootstrapMethods #0 -> lambda$init$1(MinecraftServer)
   ```
   `lambda$init$1` bci 42: `invokestatic RoleExtensionLifecycleHandler.rebuildAfterConfigLoad()` →
   ```
   rebuildAfterConfigLoad:
     0: invokedynamic #0:run  -> lambda$rebuildAfterConfigLoad$0
     5: CoreLifecycleScope.run(Runnable)
     8: RoleExtensionRegistry.INSTANCE.recomputeCompiledEntries()
    14: publishSnapshotAfterRebuild()
    17: LegacyRoleScan.INSTANCE.start()
   lambda$rebuildAfterConfigLoad$0:
     0: RoleExtensionRegistry.INSTANCE.freeze()
     6: RoleHookRegistry.INSTANCE.freeze()
    12: RoleStateApi.instance().freeze()
    20: RoleActionApi.instance().freeze()
    28: RoleCapabilityApi.instance().freeze()
   ```
   `RoleExtensionRegistry.freeze()` (idempotent, `if (frozen) return`): `validateAliasCycles()` → **`registerDeclaredSkills()`** → `recomputeCompiledEntries()` → `warnDanglingTargets()` → `frozen = true`, logs `"RoleExtensionRegistry frozen: {} patches, {} replacements, {} aliases"`. After that, `begin()`/`add()` throw `IllegalStateException("Role extension registry is frozen")`.
3. **Client:** `com.habitrain.core.client.HabiTrainCoreClient.onInitializeClient()` → bci 138 `RoleClientExtensionHooks.init()` → bci 11-16 `CoreLifecycleScope.run(lambda$init$0)` → `RoleClientExtensionApi.loadProviders()` **then immediately `RoleClientExtensionApi.freeze()`** (same lambda, bci 3 and bci 11). So client providers load *and* freeze during `onInitializeClient`.

### Relative to SRE's own role registration
`RoleExtensionRegistry.add()`/`registerAdd()` require `TMMRoles` to be reachable (it sets `tmmAccessible = true` after the first ADD; `canTouchTmmRoles()` probes `TMMRoles.getRole(...)` inside a try/catch otherwise) and require that **no role with your id already exists**. They do **not** wait for SRE's own role table to be populated. Because `habitrain_core` declares `"starrailexpress": "~4.3.0"` in `depends`, Fabric loads/initialises starrailexpress's `main` entrypoint before habitrain_core's, so SRE's built-in roles are already in `TMMRoles.ROLES` when your provider runs. *Not verified from bytecode:* I did not disassemble Fabric Loader itself to confirm entrypoint ordering; the dependency-declaration argument above is the basis.

### Is it safe for `register()` to also do other SRE/v vanilla registrations?
- **Mechanically:** it executes inside the mod-initialisation phase (`ModInitializer`), i.e. before vanilla registries freeze, so `Registry.register(...)` for an item/entity/sound from inside `register()` would execute. But nothing in Core gives your provider a defined position relative to *your own* mod's `main` entrypoint (ordering between habitrain_core and `xiaoyu` depends on Fabric's sort), so you cannot rely on your own static state being initialised.
- **It is explicitly forbidden by the docs and it is not rollback-protected:**
  - `references/01-setup-and-registration.md:80` — "一个入口回调批次内，缺必填字段、命名空间错误、重复 ID、构造/提交异常会使该批次回滚。… 回滚保护平台声明，**不保护你写文件、注册外部永久监听器或修改第三方静态集合等副作用**。"
  - `references/01-setup-and-registration.md:84` — "初始化时只声明，不等待 SERVER_STARTED 判断目标存在…"
  - `references/09-migration-and-testing.md:31` — "ADD/REPLACE 没有另行调用 TMMRoles 注册，**factory 没有外部注册副作用**。"
  - `references/01-setup-and-registration.md:68` — provider uses a public no-arg constructor and "不要在类初始化/构造器里调用运行时客户端 API 或执行注册".
  - `SKILL.md:50` — only use the callback registrar; never call load/freeze or SPI wiring yourself.
- Rollback evidence: `ProviderRegistrationTransaction.rollback()` → `restoreTransactionSnapshot` restores only registry maps/lists/sets; `RoleExtensionServiceImpl` catches `Throwable` per provider and rolls back that provider's transaction. A `Registry.register` side effect survives.

**⇒ Recommendation:** do item/entity/sound registration in `xiaoyu`'s own `ModInitializer.onInitialize()`, and keep the `habitrain:role_extensions` provider limited to `registrar.add(...)` (+ any `state`/`action`/`hooks`/`voice`/`chat` declarations). Note the warning in `09-migration-and-testing.md:14`: a direct `RoleSkill.register` must move to `RoleSkillSpec` (Q4 explains why a leftover direct call is silently clobbered at server start).

---

## Q8 — diagnostics command paths

Root: **`/habitrain roleapi`** — literal `"habitrain"` → literal `"roleapi"` in `com.habitrain.core.CommandRegistrar.roleApiRootCommand()` (bci 0-9), registered through `CommandRegistrationCallback.EVENT`.

Permission: the root `requires` predicate is `lambda$roleApiRootCommand$82`:
```
0: aload_0
1: iconst_2
2: invokevirtual CommandSourceStack.hasPermission:(I)Z
```
⇒ **permission level 2** for the whole read-only tree. Config writes are stricter: `config set …` carries `lambda$roleApiRootCommand$85+/canWriteRoleApiConfig`:
```
canWriteRoleApiConfig: CommandSourceStack.hasPermission(4) … plus an extra gate (method_43737 / method_44023 → MenuGate)
```
(doc `源码核对与验证说明.md:61`: "命令写配置除 OP4 外可能还受 MenuGate 约束".)

Full subcommand tree (bytecode literals; handler methods in `com.habitrain.core.role.diag.RoleDiagnosticsCommands` / `RoleConfigCommands`):

| command | handler |
|---|---|
| `/habitrain roleapi providers` | `RoleDiagnosticsCommands.providers()` |
| `/habitrain roleapi list` | `RoleDiagnosticsCommands.list(null)` |
| `/habitrain roleapi list <filter>` | `RoleDiagnosticsCommands.list(String)` |
| `/habitrain roleapi inspect <role>` | `RoleDiagnosticsCommands.inspect(String)` |
| `/habitrain roleapi trace <role> <field>` | `RoleDiagnosticsCommands.trace(String,String)` |
| `/habitrain roleapi aliases [role]` | `RoleDiagnosticsCommands.aliases(String)` |
| `/habitrain roleapi snapshot` | `RoleDiagnosticsCommands.snapshot()` |
| `/habitrain roleapi hooks <role>` | `RoleDiagnosticsCommands.hooks(String)` |
| `/habitrain roleapi actions [role]` | `RoleDiagnosticsCommands.actions(String)` |
| `/habitrain roleapi capabilities` | `RoleDiagnosticsCommands.capabilities()` |
| `/habitrain roleapi perf` | `RoleDiagnosticsCommands.perf()` |
| `/habitrain roleapi archive` | `RoleDiagnosticsCommands.archive()` |
| `/habitrain roleapi legacy` | `RoleDiagnosticsCommands.legacy()` |
| `/habitrain roleapi state [player <name>] [role <id>]` | `RoleDiagnosticsCommands.state(UUID,String)` |
| `/habitrain roleapi config status` | `RoleConfigCommands.status()` |
| `/habitrain roleapi config set provider <id> <on\|off>` | config write (OP4) |
| `/habitrain roleapi config set entry <entryId> <on\|off>` | config write (OP4) |
| `/habitrain roleapi config set allowGlobalHooks <on\|off>` | config write (OP4) |
| `/habitrain roleapi config winner <targetField> <winnerEntry\|none>` | config write (OP4) |
| `/habitrain roleapi manifest` | `RoleConfigCommands.manifest()` |

Accepted `<filter>` / status literals: `effective`, `disabled`, `conflict`, `invalid`, `legacy`, `broken`, `all` (also `active`, `circuit`, `round`, `lobby` appear in formatting); `on`/`off` for the `onOff` argument.

**For checking your entry specifically:**
```
/habitrain roleapi providers
/habitrain roleapi inspect role xiaoyu:changhong_xian
/habitrain roleapi list xiaoyu
/habitrain roleapi trace role xiaoyu:changhong_xian field color
/habitrain roleapi config status
```
`inspect` prints `VALID` / `INVALID` and `hash=…`; `list` prints `(none)` when empty, and `provider=…`, `via=…`, `requiredClient` markers. Config file is `config/habitrain_role_v2.json`; entry ids have the generated shape `<provider>$<entryKey>@<targetRoleId>` (copy them from diagnostics, don't hand-build). Docs: `哈比列车角色接口v2详细接入文档.md:1048-1071`, `references/08-config-and-diagnostics.md:62-85`.

---

## Could not determine / caveats
- Fabric Loader's own entrypoint invocation order was **not** disassembled (not in either given JAR). The "starrailexpress main entrypoint runs before habitrain_core main entrypoint" claim rests on the `depends` declaration in Core's `fabric.mod.json`, not on Loader bytecode.
- `RoleConfigCommands` has no command-tree literals of its own; its two public methods (`status()`, `manifest()`) are wired into `/habitrain roleapi config status` and `/habitrain roleapi manifest` by `CommandRegistrar`. The `config set` branch's exact second gate (MenuGate call chain) was identified only at the level of `canWriteRoleApiConfig` → `hasPermission(4)` + `method_43737`/`method_44023`.
- Whether Core writes declared `presentation` (name/description/icon) onto a **factory-produced** role through some other path was checked negatively: no core class references `setNameKey`/`setIcon`/`setDefaultItems`/`setShopEntries`. Only `setColor` and `setMoodType` are written post-compile (`RoleRuntimeOverlayApplier`, `RoleBaselineStore`), and those are the MODIFY-overlay path.
