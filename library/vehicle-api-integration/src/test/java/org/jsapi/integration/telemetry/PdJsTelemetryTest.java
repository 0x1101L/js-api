// Dashboard/js 78edc0b; MIT license in main telemetry/DASHBOARD_LICENSE.txt.
package org.jsapi.integration.telemetry;

import org.jsapi.integration.telemetry.Telemetry;

public final class PdJsTelemetryTest {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static void value(Telemetry t,int signal,float expected,long now,String message){
        Telemetry.Sample s=t.sample(signal,now);check(s.valid&&Math.abs(s.value-expected)<0.001f,message);
    }
    public static void main(String[] args){
        Telemetry pd=new Telemetry();pd.profile(true,false,false);
        pd.hscanPd(0xc7,8,new byte[]{0,0,100,0,0,0,0,0},1000);
        pd.hscanPd(0xc7,2,new byte[]{0,100,0,0},1100);
        value(pd,0,25,1100,"PD HSCAN RPM path");value(pd,7,50,1100,"PD HSCAN speed path");
        pd.hscanPd(0xc7,0x1d,new byte[]{0,5,0,0,0,0,0,0},1200);
        pd.hscanPd(0xc7,0x1e,new byte[]{0,3,0,0,0,0,0,0},1250);
        check(pd.sample(8,1250).valid&&pd.sample(8,1250).value==103,"PD DCT selector/current gear pairing");
        pd.hscanPd(0xc7,0x1d,new byte[]{0,8,0,0,0,0,0,0},1260);
        check("M".equals(Telemetry.gearLabel((int)pd.sample(8,1260).value)),"PD manual selector without gear shows M");
        pd.hscanPd(0xc7,0x1e,new byte[]{0,7,0,0,0,0,0,0},1270);
        check("D7".equals(Telemetry.gearLabel((int)pd.sample(8,1270).value)),"PD retains its existing selector/current gear encoding");
        check("D1".equals(Telemetry.gearLabel(101))&&"M1".equals(Telemetry.gearLabel(201))
            &&"P".equals(Telemetry.gearLabel(-1))&&"R".equals(Telemetry.gearLabel(-2))
            &&"N".equals(Telemetry.gearLabel(-3))&&"D".equals(Telemetry.gearLabel(-4))
            &&"M".equals(Telemetry.gearLabel(-5))&&"6".equals(Telemetry.gearLabel(6)),
            "combined DCT labels and existing selector/manual labels");
        check(pd.pdProfile()&&!pd.jsProfile()&&pd.pdLayoutProfile(),"PD profile selection");
        // Dashboard UI-only shift guide and layout assertions omitted.
        Telemetry js=new Telemetry();js.profile(false,true,false);
        js.hscanJs(0xc7,8,new byte[]{0,0,100,0,0,0,0,0},2000);
        js.hscanJs(0xc7,2,new byte[]{0,100,0,0},2000);
        js.hscanJs(0xc7,0x14,new byte[8],2000);
        check(!js.sample(0,2000).seen,"JS keeps the confirmed OEM RPM source authoritative");
        value(js,Telemetry.AMBIENT,-40,2000,"JS HSCAN ambient stands in before the units packet");
        value(js,7,50,2000,"JS cluster record stands in while MICOM is silent");
        js.rpm(new byte[]{0,0,100,0,0,0,0,0},2100);js.units(new byte[]{2,80,0},2110);js.speed(50,2120);
        js.hscanJs(0xc7,2,new byte[]{0,120,0,0},2120);js.hscanJs(0xc7,0x14,new byte[8],2120);
        value(js,0,25,2120,"JS OEM RPM callback retained");value(js,7,50,2120,"JS OEM speed callback retained");
        value(js,Telemetry.AMBIENT,40,2120,"JS OEM ambient callback retained");
        byte[] coolant=new byte[8];coolant[1]=(byte)176;js.hscanJs(0xc7,9,coolant,2200);
        value(js,2,84,2200,"JS uses PD-baseline coolant mapping");
        byte[] battery=new byte[8];battery[3]=(byte)142;js.hscanJs(0xc7,0x0a,battery,2250);
        value(js,Telemetry.BAT_VOLTAGE,14.2f,2250,"JS EMS14 voltage candidate");
        js.hscanJs(0xc7,0,new byte[]{0,0,75,0,0,0,0,0},2251);
        value(js,Telemetry.BAT_VOLTAGE,14.2f,2251,"other frame cannot overwrite EMS14 voltage");
        battery[3]=(byte)255;js.hscanJs(0xc7,0x0a,battery,2252);
        check(!js.sample(Telemetry.BAT_VOLTAGE,2252).valid,"invalid battery value is not current");
        byte[] tcu=new byte[8];tcu[4]=100;
        js.jsTcu11Frame(0x112,tcu,2260);check(Float.isNaN(js.dctTemperatures(2260).oddC),"other CAN ID ignored");
        js.jsTcu11Frame(0x111,tcu,2261);check(js.dctTemperatures(2261).single&&js.dctTemperatures(2261).oddC==60&&Float.isNaN(js.dctTemperatures(2261).evenC),"TCU11 candidate is a single value");
        check(Float.isNaN(js.dctTemperatures(7261).oddC),"single temperature expires");
        tcu[4]=(byte)255;js.jsTcu11Frame(0x111,tcu,7300);check(Float.isNaN(js.dctTemperatures(7300).oddC),"TCU11 unavailable value rejected");
        js.hscanJs(0xc7,0x5a,new byte[8],2300);
        check(!js.sample(Telemetry.TCS,2300).seen,"JS does not inherit JSN stability decoder");
        check(js.jsProfile()&&!js.pdProfile()&&js.pdLayoutProfile(),"JS has a separate profile with PD layout baseline");
        System.out.println("PASS "+checks+" PD/JS telemetry profile checks");
    }
}
