package de.sos.gvc.web.engine.chromium;

/**
 * Error answer of a CDP (Chrome DevTools Protocol) command.
 */
public class CdpException extends RuntimeException {

	private static final long	serialVersionUID	= 1L;

	private final long			mCode;

	public CdpException(final String message, final long code) {
		super(message + " (" + code + ")");
		mCode = code;
	}

	public long getCode() {
		return mCode;
	}
}
