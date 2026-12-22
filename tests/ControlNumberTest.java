package local.kontur.remote;
public final class ControlNumberTest {
 public static void main(String[] args){
  if(ControlNumber.parse("-11,25")!=-11.25||ControlNumber.parse(" 15.00 ")!=15||ControlNumber.parse("0,104")!=.104)throw new AssertionError("Decimal input");
  for(String invalid:new String[]{"", "-", "NaN", "Infinity", "12,3,4", "1e999"})try{ControlNumber.parse(invalid);throw new AssertionError(invalid);}catch(IllegalArgumentException expected){}
  if(!ControlNumber.inRange(-40,-40,15)||!ControlNumber.inRange(15,-40,15)||ControlNumber.inRange(15.01,-40,15))throw new AssertionError("Boundary validation");
 }
}
