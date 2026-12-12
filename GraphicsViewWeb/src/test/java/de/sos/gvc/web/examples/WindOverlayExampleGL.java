package de.sos.gvc.web.examples;

import java.io.IOException;

import de.sos.gvc.GraphicsScene;
import de.sos.gvc.GraphicsView;
import de.sos.gvc.gl.GLRenderTarget;

/**
 * {@link WindOverlayExample} rendered with the OpenGL backend of GraphicsViewGL. The web items do
 * not depend on GraphicsViewGL; they recognize the sprite caching render target at runtime.
 * <p>
 * JOGL needs access to AWT internals on Java 17+, start the example with
 * </p>
 *
 * <pre>
 * --add-exports java.base/java.lang=ALL-UNNAMED
 * --add-exports java.desktop/sun.awt=ALL-UNNAMED
 * --add-exports java.desktop/sun.java2d=ALL-UNNAMED
 * </pre>
 */
public class WindOverlayExampleGL {

	public static void main(final String[] args) throws IOException {
		final GraphicsScene scene = new GraphicsScene();
		WindOverlayExample.show(new GraphicsView(scene, new GLRenderTarget(1100, 750)), "WindOverlayExampleGL");
	}
}
