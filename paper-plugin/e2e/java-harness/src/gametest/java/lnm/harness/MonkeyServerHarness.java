package lnm.harness;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Joins the Paper sandbox (-Dlnm.server=host:port) as an unmodded client, accepts the server
 * resource pack and screenshots the Long-Nose Monkey scenarios. Scenario commands run as the
 * (opped) player; -Dlnm.jungle="x z" is a jungle location for the natural-spawn shot.
 * -Dlnm.scenario=habitat runs {@link HabitatScenario} (family photos in the jungle) instead.
 */
public class MonkeyServerHarness implements FabricClientGameTest {
	private ClientGameTestContext ctx;

	@Override
	public void runTest(final ClientGameTestContext context) {
		this.ctx = context;
		context.getInput().resizeWindow(1280, 720);
		context.runOnClient(mc -> {
			mc.options.fov().set(55);
			ServerData data = new ServerData("LNM sandbox", System.getProperty("lnm.server"), ServerData.Type.OTHER);
			data.setResourcePackStatus(ServerData.ServerPackStatus.ENABLED);
			ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(data.ip), data, false, null);
		});
		context.waitFor(mc -> mc.player != null && mc.level != null, 20 * 120);
		context.waitTicks(100); // resource pack download + reload
		log("joined; server packs: " + this.ctx.computeOnClient(mc -> mc.getDownloadedPackSource().toString()));
		if ("habitat".equals(System.getProperty("lnm.scenario"))) {
			new HabitatScenario(context).run();
			log("done");
			return;
		}

		cmd("gamemode creative");
		cmd("time set 6000");
		cmd("weather clear");
		cmd("gamerule advance_time false");
		cmd("tp @s 0 200 0");
		context.waitTicks(20);
		cmd("fill -6 99 -6 6 99 6 minecraft:grass_block");
		cmd("fill -6 100 -6 6 104 6 minecraft:air");
		cmd("kill @e[type=wolf,distance=..40]");
		context.waitTicks(10);

		// 1. wild adult, three-quarter view
		cmd("monkey spawn wild 1 0.5 100 0.5");
		cmd("tp @s 2.2 100 -1.6");
		context.waitTicks(60);
		look(0.5, 100.6, 0.5);
		context.waitTicks(15);
		shot("01_wild_adult");

		// 2. baby next to the adult
		cmd("monkey spawn baby 1 1.6 100 0.8");
		context.waitTicks(60);
		look(1.0, 100.4, 0.6);
		context.waitTicks(10);
		shot("02_baby_next_to_adult");
		cmd("kill @e[type=wolf,distance=..40]");
		context.waitTicks(10);

		// 3. tamed, sitting, default red collar (taming orders it to sit)
		cmd("monkey spawn tamed 1 0.5 100 0.5");
		cmd("tp @s 2.3 100.4 -0.6");
		context.waitTicks(60);
		look(0.5, 100.55, 0.5);
		context.waitTicks(15);
		shot("03_tamed_sitting_red_collar");
		cmd("data get entity @e[type=wolf,sort=nearest,limit=1] CollarColor");

		// 4. dye the collar blue through the rig hitbox (forwarded right-click)
		cmd("clear @s");
		cmd("give @s minecraft:blue_dye 4");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
		context.waitTicks(5);
		look(0.5, 100.5, 0.5);
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(20);
		look(0.5, 100.55, 0.5);
		context.waitTicks(5);
		shot("04_tamed_sitting_blue_collar_after_dye");
		cmd("data get entity @e[type=wolf,sort=nearest,limit=1] CollarColor");

		// 5. right-click with an empty hand toggles sit/stand
		cmd("clear @s");
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitTicks(30);
		shot("05_tamed_standing_after_click");
		cmd("data get entity @e[type=wolf,sort=nearest,limit=1] OrderedToSit");

		// 6. taming a wild monkey with apples through the hitbox (1 in 3 per apple)
		cmd("kill @e[type=wolf,distance=..40]");
		cmd("gamemode survival");
		cmd("monkey spawn wild 1 0.5 100 0.5");
		cmd("give @s minecraft:apple 32");
		context.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
		context.waitTicks(40);
		for (int i = 0; i < 12; i++) {
			look(0.5, 100.5, 0.5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(8);
		}
		shot("06_after_apple_taming_attempts");
		cmd("data get entity @e[type=wolf,sort=nearest,limit=1] Owner");
		cmd("gamemode creative");

		// 7. natural spawn in a jungle (new chunks; sandbox uses a high new-chunk chance)
		String[] jungle = System.getProperty("lnm.jungle", "").trim().split("\\s+");
		if (jungle.length == 2) {
			cmd("tp @s " + jungle[0] + " 200 " + jungle[1]);
			cmd("effect give @s minecraft:night_vision 600 0 true");
			context.waitTicks(20 * 25);
			cmd("tp @s " + jungle[0] + " ~ " + jungle[1]);
			context.waitTicks(40);
			List<Vec3> rigs = this.ctx.computeOnClient(MonkeyServerHarness::monkeyHeads);
			log("monkey rigs visible near jungle: " + rigs.size());
			if (!rigs.isEmpty()) {
				Vec3 m = rigs.get(0);
				cmd(String.format(java.util.Locale.ROOT, "tp @s %.1f %.1f %.1f", m.x + 3.0, m.y + 1.0, m.z + 3.0));
				context.waitTicks(40);
				List<Vec3> again = this.ctx.computeOnClient(MonkeyServerHarness::monkeyHeads);
				Vec3 t = again.isEmpty() ? m : again.get(0);
				look(t.x, t.y, t.z);
				context.waitTicks(10);
			}
			shot("07_natural_spawn_in_jungle");
		}
		log("done");
	}

	/** Positions of monkey head part displays (item model longnosemonkey:monkey/head), nearest first. */
	private static List<Vec3> monkeyHeads(final Minecraft mc) {
		List<Vec3> out = new ArrayList<>();
		Identifier head = Identifier.fromNamespaceAndPath("longnosemonkey", "monkey/head");
		for (Entity e : mc.level.entitiesForRendering()) {
			if (e instanceof Display.ItemDisplay d && head.equals(d.getItemStack().get(DataComponents.ITEM_MODEL))) {
				out.add(e.position().add(0, 0.8, 0));
			}
		}
		Vec3 me = mc.player.position();
		out.sort(Comparator.comparingDouble(v -> v.distanceToSqr(me)));
		return out;
	}

	private void look(final double x, final double y, final double z) {
		this.ctx.runOnClient(mc -> {
			Vec3 eye = mc.player.getEyePosition();
			double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
			float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
			float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
			mc.player.setYRot(yaw);
			mc.player.setXRot(pitch);
		});
	}

	private void cmd(final String command) {
		this.ctx.runOnClient(mc -> mc.player.connection.sendCommand(command));
		this.ctx.waitTicks(4);
	}

	private void shot(final String name) {
		this.ctx.waitTicks(2);
		log("screenshot " + name + " -> " + this.ctx.takeScreenshot("lnm_" + name));
	}

	private static void log(final String message) {
		System.out.println("[lnm-harness] " + message);
	}
}
