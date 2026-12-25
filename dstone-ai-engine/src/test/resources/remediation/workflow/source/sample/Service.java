package sample;

public class Service {

	public void first(Exception e) {
		e.printStackTrace();
	}

	public void second(Exception e) {
		e.printStackTrace();
	}

	public void third(Exception e) {
		e.printStackTrace();
	}

	public boolean same(Object left, Object right) {
		return left.equals(right);
	}

	public String open = "a";

	public String shared = "b";

	public String echo = "c";

	public String note1 = "d";

	public String note2 = "e";

	public String note3 = "f";

	public String note4 = "g";

	public boolean sameName(Object left, Object right) {
		return left.equals(right);
	}

	public boolean sameCode(Object left, Object right) {
		return left.equals(right);
	}

}
