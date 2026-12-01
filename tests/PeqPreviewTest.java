package local.kontur.remote;
import java.util.Arrays;
import java.util.HexFormat;

public class PeqPreviewTest {
 static void eq(int[] a,int[] b) {if(!Arrays.equals(a,b))throw new AssertionError(Arrays.toString(a)+" != "+Arrays.toString(b));}
 static void bytes(String hex,byte[] b) {if(!Arrays.equals(HexFormat.of().parseHex(hex),b))throw new AssertionError(HexFormat.of().formatHex(b)+" != "+hex);}
 static void rejects(Runnable r){try{r.run();}catch(IllegalArgumentException expected){return;}throw new AssertionError("Accepted unsupported input");}
 public static void main(String[] args){
  // Signed Q24 values from the real 15005-byte settings snapshot, OUT5 bands 1..5.
  eq(PeqPreview.coefficients(140,5,-9),new int[]{16718668,-33466598,16749335,-16690787,33466598});
  eq(PeqPreview.coefficients(1100,5,-9),new int[]{16325559,-32802492,16562129,-16110472,32802492});
  eq(PeqPreview.coefficients(380,4,5),new int[]{16632770,-33440105,16817680,-16673234,33440105});
  eq(PeqPreview.coefficients(730,7,-5),new int[]{16619161,-33314041,16732940,-16574885,33314041});
  eq(PeqPreview.coefficients(850,2,-3),new int[]{16225402,-32857348,16682857,-16131044,32857348});
  eq(PeqPreview.coefficients(1000,4.362,1),new int[]{16512300,-33233441,16792449,-16527533,33233441});
  eq(PeqPreview.coefficients(1000,4.362,0),new int[]{0,0,16777216,0,0});
  // Exact application payloads from потыкал эквалайзер.pcapng.
  bytes("7b281b835c313c0000003c000000000000000000000000000000000000000000",PeqPreview.header());
  bytes("998bd55b1b170105600000fbf52cfe04e5df01003b81ff03cf5301fb1a21000004b2000000050000408f400000000000401172b020c49ba63ff0000000000000",PeqPreview.payload(2,1,1000,4.362,1,0,0));
  bytes("fed8e1051c120105600000fbf52cfe04e5df01003b81ff03cf5301fb1a21000004fd000000050000408f400000000000401172b020c49ba63ff0000000000000",PeqPreview.payload(1,1,1000,4.362,1,0,0));
  bytes("775358db1b17010560000000000000000000010000000000000000000000000004b2000000050000408f40000000000040133389b821bb410000000000000000",PeqPreview.payload(2,1,1000,4.80033004480248,0,0,0));
  bytes("10006c851c12010560000000000000000000010000000000000000000000000004fd000000050000408f40000000000040133389b821bb410000000000000000",PeqPreview.payload(1,1,1000,4.80033004480248,0,0,0));
  bytes("5d97b4a71b17010560000000000000000000010000000000000000000000000004b2000000050001408f400000000000401172b020c49ba60000000000000000",PeqPreview.payload(2,1,1000,4.362,0,0,1));
  bytes("e0f5453c1b17010560000000000000000000010000000000000000000000000004b2000000050100408f40000000000040133389b821bb410000000000000000",PeqPreview.payload(2,1,1000,4.80033004480248,0,1,0));
  rejects(()->PeqPreview.payload(3,1,1000,4,0,0,0));
  rejects(()->PeqPreview.payload(1,6,1000,4,0,0,0));
  rejects(()->PeqPreview.payload(1,1,1000,4,0,1,1));
  rejects(()->PeqPreview.coefficients(1000,0,0));
  rejects(()->PeqPreview.coefficients(Double.NaN,4,0));
  rejects(()->PeqPreview.coefficients(1000,4,6));
  rejects(()->Protocol.frame(0x28,new byte[0]));
  System.out.println("PASS: 7 coefficient vectors, exact PEQ header and 6 captured payloads; offline-only guards");
 }
}
