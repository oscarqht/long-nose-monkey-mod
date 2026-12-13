package com.longnosemonkey.paper;

import org.bukkit.NamespacedKey;

/** Persistent data keys. The namespace is fixed so data survives plugin renames. */
public final class MonkeyKeys {
	/** Marks a vanilla wolf as a Long-Nose Monkey (byte 1). */
	public static final NamespacedKey MONKEY = NamespacedKey.fromString("longnosemonkey:monkey");
	/** On rig entities: the monkey (wolf) UUID they belong to. */
	public static final NamespacedKey RIG = NamespacedKey.fromString("longnosemonkey:rig");
	/** Marks the Long-Nose Monkey spawn egg item. */
	public static final NamespacedKey SPAWN_EGG = NamespacedKey.fromString("longnosemonkey:spawn_egg");

	private MonkeyKeys() {
	}
}
