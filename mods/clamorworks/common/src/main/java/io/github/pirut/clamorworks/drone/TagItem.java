package io.github.pirut.clamorworks.drone;

import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.machine.TipItem;

/** One of the four tags. What it does on a chest is in {@link TagUse}. */
public final class TagItem extends TipItem {
    public final Role role;

    public TagItem(Role role, Properties properties) {
        super(properties);
        this.role = role;
    }
}
