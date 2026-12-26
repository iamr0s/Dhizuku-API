package com.rosan.dhizuku.api;

import android.content.ComponentName;
import android.os.Build;
import android.os.Bundle;

import com.rosan.dhizuku.shared.DhizukuVariables;

/**
 * Arguments for binding a user service.
 */
public class DhizukuUserServiceArgs {
    private final Bundle bundle;

    /**
     * Copy the given arguments.
     */
    public DhizukuUserServiceArgs(DhizukuUserServiceArgs args) {
        this(args.bundle);
    }

    /**
     * Create arguments for the user service {@code name}.
     */
    public DhizukuUserServiceArgs(ComponentName name) {
        bundle = new Bundle();
        setComponentName(name);
    }

    /**
     * Create arguments from a bundle built by {@link #build()}.
     */
    public DhizukuUserServiceArgs(Bundle bundle) {
        // defensive copy: the caller keeps ownership of the original bundle
        this.bundle = new Bundle(bundle);
        if (getComponentName() == null)
            throw new IllegalArgumentException("bundle does not contain a component name");
    }

    /**
     * Set the user service component. Returns {@code this} for chaining.
     */
    public DhizukuUserServiceArgs setComponentName(ComponentName name) {
        bundle.putParcelable(DhizukuVariables.PARAM_COMPONENT, name);
        return this;
    }

    /**
     * Get the user service component.
     */
    public ComponentName getComponentName() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            return bundle.getParcelable(DhizukuVariables.PARAM_COMPONENT, ComponentName.class);
        return bundle.getParcelable(DhizukuVariables.PARAM_COMPONENT);
    }

    /**
     * Build the bundle passed to the server.
     */
    public Bundle build() {
        Bundle bundle = new Bundle();
        bundle.putAll(this.bundle);
        return bundle;
    }

    /**
     * Get the user service component as a short flattened string.
     */
    public String flattenToShortString() {
        ComponentName name = getComponentName();
        if (name == null) throw new IllegalStateException("component name is not set");
        return name.flattenToShortString();
    }
}
