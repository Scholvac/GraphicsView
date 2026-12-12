package de.sos.gvc.web.items;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;

import de.sos.gvc.GraphicsItem;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.log.GVLog;
import de.sos.gvc.rt.IRenderTarget;

/**
 * Support for render targets that cache the rasterized items, like the OpenGL backend of
 * GraphicsViewGL - without a compile time dependency.
 * <p>
 * Such a render target rasterizes each item once into a texture ("sprite") and reuses it until
 * the item reports a change. It is recognized by its public method
 * {@code invalidateSprite(GraphicsItem)}, which web items call for every new frame. Unlike
 * {@link GraphicsItem#markDirty()} this works for child items as well (GraphicsViewGL only
 * observes top level items) and does not mark the whole scene as dirty, which would cause an
 * additional repaint.
 * </p>
 */
public final class RenderBackends {

	private static final Logger								LOG					= GVLog.getLogger(RenderBackends.class);

	/** Largest sprite rasterized by GraphicsViewGL per item ({@code AbstractGLRenderTarget.MAX_SPRITE_SIZE}). */
	public static final int									MAX_SPRITE_SIZE		= 2048;

	private static final Map<Class<?>, Optional<MethodHandle>>	sInvalidators	= new ConcurrentHashMap<>();

	private RenderBackends() {
	}

	/** @return true if the render target of the view caches item sprites */
	public static boolean isSpriteCaching(final GraphicsView view) {
		final IRenderTarget rt = view != null ? view.getRenderTarget() : null;
		return rt != null && invalidator(rt.getClass()).isPresent();
	}

	/**
	 * Invalidates the cached sprite of one item.
	 *
	 * @return false if the render target does not cache sprites (or the call failed)
	 */
	public static boolean invalidateSprite(final GraphicsView view, final GraphicsItem item) {
		final IRenderTarget rt = view.getRenderTarget();
		if (rt == null)
			return false;
		final Optional<MethodHandle> mh = invalidator(rt.getClass());
		if (mh.isEmpty())
			return false;
		try {
			mh.get().invoke(rt, item);
			return true;
		} catch (final Throwable t) {
			LOG.debug("invalidateSprite failed", t);
			return false;
		}
	}

	private static Optional<MethodHandle> invalidator(final Class<?> renderTargetClass) {
		return sInvalidators.computeIfAbsent(renderTargetClass, c -> {
			try {
				return Optional.of(MethodHandles.publicLookup().findVirtual(c, "invalidateSprite", MethodType.methodType(void.class, GraphicsItem.class)));
			} catch (final ReflectiveOperationException | IllegalArgumentException e) {
				return Optional.empty();
			}
		});
	}
}
