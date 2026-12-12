package de.sos.gvc.web.sync;

import java.awt.geom.AffineTransform;
import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Derives {@link ViewportState}s from a GraphicsView transform and remembers the states recently
 * sent to the page.
 * <p>
 * A page using {@code gvw.onViewport} marks each frame with the sequence number of the viewport it
 * shows ({@link FrameMarker}). With {@link #forMarker(int)} each frame can be placed in the scene
 * at exactly the viewport it has been rendered for. Web content therefore stays locked to the
 * native items while panning or zooming, although the page needs some milliseconds to catch up.
 * </p>
 * Thread safe.
 */
public class ViewportTracker {

	private static final int				HISTORY_SIZE	= 64;

	private final IViewportMapper			mMapper;
	private final ArrayDeque<ViewportState>	mHistory		= new ArrayDeque<>();
	private volatile int					mOverscan;
	private volatile double					mRenderScale;
	private ViewportState					mLatestSent;
	private ViewportState					mLatestAcknowledged;

	/**
	 * @param overscan    margin around the visible area (CSS pixel)
	 * @param renderScale page pixels per screen pixel
	 */
	public ViewportTracker(final IViewportMapper mapper, final int overscan, final double renderScale) {
		mMapper = mapper != null ? mapper : IViewportMapper.SCENE;
		setOverscan(overscan);
		setRenderScale(renderScale);
	}

	public void setOverscan(final int px) {
		mOverscan = Math.max(0, px);
	}

	public int getOverscan() {
		return mOverscan;
	}

	public void setRenderScale(final double scale) {
		mRenderScale = scale > 0 ? scale : 1;
	}

	public double getRenderScale() {
		return mRenderScale;
	}

	/**
	 * @param sceneToScreen transformation of the GraphicsView (scene &rarr; component pixel)
	 * @param screenWidth   component width in pixel
	 * @param screenHeight  component height in pixel
	 */
	public ViewportState compute(final AffineTransform sceneToScreen, final int screenWidth, final int screenHeight, final long sequence) {
		final int				m			= mOverscan;
		final AffineTransform	sceneToPage	= AffineTransform.getTranslateInstance(m, m);
		sceneToPage.concatenate(sceneToScreen);
		final ViewportState state = new ViewportState(sequence, Math.max(1, screenWidth + 2 * m), Math.max(1, screenHeight + 2 * m), mRenderScale, m,
				sceneToPage, null);
		return state.with(sequence, mMapper.map(state));
	}

	public synchronized void sent(final ViewportState state) {
		mLatestSent = state;
		mHistory.addLast(state);
		while (mHistory.size() > HISTORY_SIZE)
			mHistory.removeFirst();
	}

	public synchronized ViewportState getLatestSent() {
		return mLatestSent;
	}

	/** The page reported that it applied the viewport with the given sequence number. */
	public synchronized void acknowledged(final long sequence) {
		for (final ViewportState s : mHistory)
			if (s.getSequence() == sequence)
				mLatestAcknowledged = s;
		// clearly outdated states can no longer appear (keep a few for frames in flight)
		final Iterator<ViewportState> it = mHistory.iterator();
		while (it.hasNext() && mHistory.size() > 1) {
			if (it.next().getSequence() >= sequence - 8)
				break;
			it.remove();
		}
	}

	/** @return the most recent state the page reported as applied, {@code null} if the page does not use gvw.onViewport */
	public synchronized ViewportState getLatestAcknowledged() {
		return mLatestAcknowledged;
	}

	/**
	 * @param marker value decoded with {@link FrameMarker#decode}
	 * @return the newest sent state with that sequence number (modulo {@value FrameMarker#MODULO}) or {@code null}
	 */
	public synchronized ViewportState forMarker(final int marker) {
		if (marker < 0)
			return null;
		ViewportState best = null;
		for (final ViewportState s : mHistory)
			if (s.getSequence() % FrameMarker.MODULO == marker)
				best = s;
		return best;
	}

	/** Forgets the history, e.g. after the page loaded a new document; the latest state stays available. */
	public synchronized void reset() {
		mHistory.clear();
		mLatestAcknowledged = null;
		if (mLatestSent != null)
			mHistory.add(mLatestSent);
	}
}
