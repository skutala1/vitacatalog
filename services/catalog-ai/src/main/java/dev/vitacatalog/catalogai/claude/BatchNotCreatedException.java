package dev.vitacatalog.catalogai.claude;

public class BatchNotCreatedException extends RuntimeException {

	private final boolean certain;

	BatchNotCreatedException(boolean certain) {
		super(certain ? "The batch was refused" : "It isn't known whether the batch was created");
		this.certain = certain;
	}

	/** False if the batch may exist anyway, for example because the connection broke. */
	public boolean isCertain() {
		return certain;
	}

}
