package dev.vitacatalog.catalogai.claude;

/** The state or the results of a batch can't be read. */
public class BatchUnavailableException extends RuntimeException {

	private final boolean gone;

	BatchUnavailableException(boolean gone) {
		super(gone ? "Claude doesn't have this batch" : "The batch can't be read right now");
		this.gone = gone;
	}

	/** True if trying again won't help. */
	public boolean isGone() {
		return gone;
	}

}
