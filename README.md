# Invite Friends (Fabric, Minecraft Java 1.21.1)

## Build
1. Install JDK 21 and Gradle 8.10.
2. In this folder, run: `gradle build`
3. The mod is `build/libs/invite-friends-1.0.0.jar`.

## Install (host only)
1. Install Fabric Loader for 1.21.1.
2. Put the mod jar and Fabric API in your `mods` folder.

## Play
1. Open a singleplayer world and type `/invite`.
2. Send the copied address to your friend.
3. Your friend picks Multiplayer, then Direct Connection, and pastes it.

Your friend needs Java Edition 1.21.1. They don't need this mod.

## Good to know
- The address contains your public IP. Share it only with people you trust.
- It needs UPnP turned on in your router. If your provider blocks incoming
  connections, use a tunnel such as playit.gg.
- Allow Java through your firewall if asked.
- Closing the world removes the router rule. If the game crashes, the rule
  may stay until you delete it or restart the router.
