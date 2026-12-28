import com.vicoleagues.sablehorizon.navigation.DescentBrake;

public final class BrakeChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
    public static void main(String[] args) {
        var brake = new DescentBrake();
        double dt = .05;
        check(!brake.sample(1, dt));
        check(brake.request(-12, 10, dt) == 0);
        check(brake.sample(.99, dt));
        check(brake.sample(1.07, dt));
        check(!brake.sample(1.08, dt));
        check(!brake.sample(1.01, dt));
        check(brake.request(-12, 10, dt) == 0);
        for (int i=0; i<10; i++) {
            check(brake.sample(.8, dt));
            check(brake.request(-12, 10, dt) == 0);
        }
        for (int i=1; i<=10; i++) {
            check(!brake.sample(2, dt));
            check(brake.request(-12, 10, dt) == Math.min(i*2.5, 10));
        }
        check(brake.request(-2, 10, dt) == 2);
        check(brake.request(0, 10, dt) == 0);
        check(brake.request(-12, 10, dt) == 0);
        for (int scenario=0; scenario<5; scenario++) {
            for(int i=0; i<6; i++) brake.sample(.5, dt);
            brake.sample(2, dt);
            switch (scenario) {
                case 0 -> brake.reset();
                case 1 -> brake.cancel();
                case 2 -> check(brake.request(-12, -1, dt) == 0);
                case 3 -> { for(int i=0; i<61; i++) brake.sample(2, dt); }
                case 4 -> check(!brake.sample(Double.NaN, dt));
            }
            check(brake.request(-12, 10, dt) == 0);
        }
        System.out.println("Brake checks passed");
    }
}
