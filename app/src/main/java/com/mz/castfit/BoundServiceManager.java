package com.mz.castfit;

import org.jupnp.model.DefaultServiceManager;
import org.jupnp.model.meta.LocalService;

/**
 * jUPnP's DefaultServiceManager normally reflects a fresh implementation instance.
 * We already created the service objects (so they can hold a PlayerController),
 * so hand those exact instances back instead.
 */
final class BoundServiceManager<T> extends DefaultServiceManager<T> {

    private final T impl;

    BoundServiceManager(LocalService<T> service, Class<T> clazz, T impl) {
        super(service, clazz);
        this.impl = impl;
    }

    @Override
    protected T createServiceInstance() {
        return impl;
    }
}
