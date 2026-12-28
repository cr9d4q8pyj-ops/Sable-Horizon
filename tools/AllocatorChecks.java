import com.vicoleagues.sablehorizon.navigation.ThrustAllocator;
import com.vicoleagues.sablehorizon.navigation.ThrustAllocator.Jet;
import org.joml.Vector3d;
import java.util.Random;

class AllocatorChecks {
    static final Random rng=new Random(803);
    static Vector3d random(double scale){
        return new Vector3d(rng.nextGaussian(),rng.nextGaussian(),rng.nextGaussian()).mul(scale);
    }
    public static void main(String[] args){
        int cases=1000;
        for(int k=0;k<cases;k++){
            var jets=new Jet[1+rng.nextInt(12)];
            for(int i=0;i<jets.length;i++)
                jets[i]=new Jet(random(3),random(1),rng.nextInt(100),rng.nextInt(91)*Math.PI/180);
            var result=ThrustAllocator.solve(jets,random(200),random(100));
            var f=new Vector3d();var t=new Vector3d();
            for(int i=0;i<jets.length;i++){
                var v=result.commands()[i];var j=jets[i];
                if(!v.isFinite()||v.length()>j.capacity()+1e-7||v.dot(j.axis())+1e-7<v.length()*Math.cos(j.halfAngle()))
                    throw new AssertionError("cap or cone violation "+k);
                f.add(v);t.add(new Vector3d(j.arm()).cross(v));
            }
            if(f.distance(result.force())>1e-8||t.distance(result.torque())>1e-8)throw new AssertionError("wrench");
        }
        System.out.println("Passed "+cases+" bounded cone and force/torque reconstruction cases");
    }
}
