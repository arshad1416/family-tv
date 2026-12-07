package app.familytv.addon.rdplus;

import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Strict JSON and DTO boundary. No Android dependency and no credential storage. */
final class Wire {
    static final int REQUEST = 16384, RESULT = 131072, SELECTION = 4096;
    static final Set<String> ERRORS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("NotInstalled","UntrustedPeer","IncompatibleVersion","NotConfigured","IdentityUnverified","SessionChanged","Cancelled","Busy","ExpiredSelection","ProviderBlocked","ProviderFailure","InvalidResponse")));
    static final class Failure extends RuntimeException {
        final String code;
        Failure(String code) { super(null, null, false, false); this.code = error(code); }
    }
    static String error(String value) { return ERRORS.contains(value == null ? "" : value) ? value : "ProviderFailure"; }
    static boolean id(String s) { return s != null && s.matches("[A-Za-z0-9_.:-]{1,128}"); }
    static boolean key(String s) { return s != null && s.matches("[A-Za-z0-9]{16,512}"); }
    static Set<String> pins(String input) {
        if(input==null||input.isEmpty()||input.length()>16*65) return Collections.emptySet();
        Set<String> pins=new HashSet<>();
        for(String pin:input.split(",",-1)){if(!pin.matches("[A-Fa-f0-9]{64}"))return Collections.emptySet();pins.add(pin.toLowerCase(Locale.ROOT));}
        return Collections.unmodifiableSet(pins);
    }
    static boolean bounded(String s,int max) {
        if(s==null||s.length()>max)return false;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(Character.isHighSurrogate(c)){if(++i>=s.length()||!Character.isLowSurrogate(s.charAt(i)))return false;}else if(Character.isLowSurrogate(c))return false;}
        return s.getBytes(StandardCharsets.UTF_8).length<=max;
    }
    static String text(Object o,int max,boolean empty) {
        if(!(o instanceof String)||!bounded((String)o,max)||(!empty&&((String)o).isEmpty()))throw new Failure("InvalidResponse");
        String s=(String)o;for(int i=0;i<s.length();i++)if(s.charAt(i)<32||s.charAt(i)==127)throw new Failure("InvalidResponse");return s;
    }
    static long integer(Object o,long min,long max) {if(!(o instanceof Long)||(Long)o<min||(Long)o>max)throw new Failure("InvalidResponse");return (Long)o;}
    @SuppressWarnings("unchecked") static Map<String,Object> map(Object o) {if(!(o instanceof Map))throw new Failure("InvalidResponse");return (Map<String,Object>)o;}
    @SuppressWarnings("unchecked") static List<Object> array(Object o) {if(!(o instanceof List))throw new Failure("InvalidResponse");return (List<Object>)o;}
    static void fields(Map<String,Object> map,String... fields){if(!map.keySet().equals(new HashSet<>(Arrays.asList(fields))))throw new Failure("InvalidResponse");}
    static Map<String,Object> object(String s,int max){if(!bounded(s,max))throw new Failure("InvalidResponse");Parser p=new Parser(s);Object value=p.value(0);p.space();if(p.pos!=s.length())throw new Failure("InvalidResponse");return map(value);}
    static boolean url(Object value) {
        try {
            String address = text(value, 8192, false);
            URI uri = new URI(address);
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            String authority = uri.getRawAuthority();
            boolean exactAuthority = host.equalsIgnoreCase(authority)
                || (host + ":443").equalsIgnoreCase(authority);
            return "https".equals(uri.getScheme()) && exactAuthority
                && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                && (uri.getPort() == -1 || uri.getPort() == 443)
                && (host.equals("download.real-debrid.com") || host.endsWith(".download.real-debrid.com"));
        } catch (Exception ignored) {
            return false;
        }
    }
    static Map<String,Object> obj(Object... pairs){Map<String,Object> out=new TreeMap<>();for(int i=0;i<pairs.length;i+=2)out.put((String)pairs[i],pairs[i+1]);return out;}
    static String json(Object o){StringBuilder out=new StringBuilder();write(o,out);return out.toString();}
    private static void write(Object o,StringBuilder out){
        if(o==null){out.append("null");return;}if(o instanceof String){out.append('"');String s=(String)o;for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){case '"':out.append("\\\"");break;case '\\':out.append("\\\\");break;case '\n':out.append("\\n");break;case '\r':out.append("\\r");break;case '\t':out.append("\\t");break;default:if(c<32)out.append(String.format(Locale.ROOT,"\\u%04x",(int)c));else out.append(c);}}out.append('"');return;}
        if(o instanceof Map){out.append('{');boolean first=true;for(Map.Entry<?,?> e:((Map<?,?>)o).entrySet()){if(!first)out.append(',');first=false;write(e.getKey(),out);out.append(':');write(e.getValue(),out);}out.append('}');return;}
        if(o instanceof List){out.append('[');boolean first=true;for(Object v:(List<?>)o){if(!first)out.append(',');first=false;write(v,out);}out.append(']');return;}
        if(o instanceof Number||o instanceof Boolean){out.append(o);return;}throw new Failure("InvalidResponse");
    }
    private static final class Parser {
        final String s;int pos;Parser(String s){this.s=s;}
        void space(){while(pos<s.length()&&" \t\r\n".indexOf(s.charAt(pos))>=0)pos++;}
        boolean take(char c){space();if(pos<s.length()&&s.charAt(pos)==c){pos++;return true;}return false;}
        Object value(int depth){space();if(pos>=s.length())throw new Failure("InvalidResponse");char c=s.charAt(pos);
            if(c=='{'||c=='['){if(depth>=32)throw new Failure("InvalidResponse");pos++;boolean object=c=='{';char end=object?'}':']';Map<String,Object> map=new TreeMap<>();List<Object> list=new ArrayList<>();if(take(end))return object?map:list;
                do{String key=null;if(object){key=string();if(!take(':')||map.containsKey(key))throw new Failure("InvalidResponse");}Object v=value(depth+1);if(object)map.put(key,v);else list.add(v);if(take(end))return object?map:list;}while(take(','));throw new Failure("InvalidResponse");}
            if(c=='"')return string();if(s.startsWith("true",pos)){pos+=4;return true;}if(s.startsWith("false",pos)){pos+=5;return false;}if(s.startsWith("null",pos)){pos+=4;return null;}
            int start=pos;if(c=='-')pos++;if(pos>=s.length())throw new Failure("InvalidResponse");if(s.charAt(pos)=='0')pos++;else{if(s.charAt(pos)<'1'||s.charAt(pos)>'9')throw new Failure("InvalidResponse");digits();}boolean integral=true;if(pos<s.length()&&s.charAt(pos)=='.'){integral=false;pos++;if(!digits())throw new Failure("InvalidResponse");}if(pos<s.length()&&(s.charAt(pos)=='e'||s.charAt(pos)=='E')){integral=false;pos++;if(pos<s.length()&&(s.charAt(pos)=='+'||s.charAt(pos)=='-'))pos++;if(!digits())throw new Failure("InvalidResponse");}if(pos-start>128)throw new Failure("InvalidResponse");try{return integral?Long.valueOf(s.substring(start,pos)):new BigDecimal(s.substring(start,pos));}catch(NumberFormatException e){throw new Failure("InvalidResponse");}
        }
        boolean digits(){int start=pos;while(pos<s.length()&&s.charAt(pos)>='0'&&s.charAt(pos)<='9')pos++;return pos>start;}
        String string(){if(!take('"'))throw new Failure("InvalidResponse");StringBuilder out=new StringBuilder();boolean low=false;while(pos<s.length()){char c=s.charAt(pos++);if(c=='"'){if(low)throw new Failure("InvalidResponse");return out.toString();}if(c<32)throw new Failure("InvalidResponse");if(c=='\\'){if(pos>=s.length())throw new Failure("InvalidResponse");char e=s.charAt(pos++);switch(e){case '"':case '/':case '\\':c=e;break;case 'b':c='\b';break;case 'f':c='\f';break;case 'n':c='\n';break;case 'r':c='\r';break;case 't':c='\t';break;case 'u':int unit=0;for(int j=0;j<4;j++){if(pos>=s.length())throw new Failure("InvalidResponse");char h=s.charAt(pos++);int d=h>='0'&&h<='9'?h-'0':h>='a'&&h<='f'?h-'a'+10:h>='A'&&h<='F'?h-'A'+10:-1;if(d<0)throw new Failure("InvalidResponse");unit=unit*16+d;}c=(char)unit;break;default:throw new Failure("InvalidResponse");}}
            if(low){if(!Character.isLowSurrogate(c))throw new Failure("InvalidResponse");low=false;}else if(Character.isHighSurrogate(c))low=true;else if(Character.isLowSurrogate(c))throw new Failure("InvalidResponse");out.append(c);}throw new Failure("InvalidResponse");}
    }
    private Wire(){}
}
