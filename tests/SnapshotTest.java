package local.kontur.remote;
public class SnapshotTest{
 public static void main(String[] args)throws Exception{
 double[] d={0,1.75,2,2.5,2.75,3};long[] v={0x1000000,0x139241a,0x14248f0,0x15561a9,0x15f599a,0x1699c0f};
 for(int i=0;i<d.length;i++){if(Snapshot.encode(d[i])!=v[i]||Math.abs(Snapshot.db(v[i])-d[i])>0.00001)throw new AssertionError("Gain "+d[i]);}
 try{Snapshot.describe(new byte[Protocol.SIZE]);throw new AssertionError("Invalid layout accepted");}catch(java.io.IOException expected){}
 System.out.println("PASS: captured gain vectors and layout rejection");
 }
}
