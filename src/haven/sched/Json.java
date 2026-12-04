package haven.sched;

import java.util.*;

/**
 * Just enough JSON for the Discord connection: parse into Map / List /
 * String / Double / Boolean / null, and write the same back.
 */
public class Json {
    private final String s;
    private int i = 0;

    private Json(String s) {this.s = s;}

    public static Object parse(String s) {
	Json j = new Json(s);
	Object v = j.value();
	j.ws();
	return(v);
    }

    private void ws() {
	while((i < s.length()) && Character.isWhitespace(s.charAt(i)))
	    i++;
    }

    private Object value() {
	ws();
	if(i >= s.length())
	    throw(new IllegalArgumentException("JSON: unexpected end"));
	char c = s.charAt(i);
	switch(c) {
	case '{': {
	    i++;
	    Map<String, Object> m = new LinkedHashMap<>();
	    ws();
	    if(s.charAt(i) == '}') {i++; return(m);}
	    while(true) {
		ws();
		String k = str();
		ws();
		expect(':');
		m.put(k, value());
		ws();
		if(s.charAt(i) == ',') {i++; continue;}
		expect('}');
		return(m);
	    }
	}
	case '[': {
	    i++;
	    List<Object> l = new ArrayList<>();
	    ws();
	    if(s.charAt(i) == ']') {i++; return(l);}
	    while(true) {
		l.add(value());
		ws();
		if(s.charAt(i) == ',') {i++; continue;}
		expect(']');
		return(l);
	    }
	}
	case '"': return(str());
	case 't': i += 4; return(Boolean.TRUE);
	case 'f': i += 5; return(Boolean.FALSE);
	case 'n': i += 4; return(null);
	default: {
	    int st = i;
	    while((i < s.length()) && ("+-0123456789.eE".indexOf(s.charAt(i)) >= 0))
		i++;
	    return(Double.parseDouble(s.substring(st, i)));
	}
	}
    }

    private void expect(char c) {
	if((i >= s.length()) || (s.charAt(i) != c))
	    throw(new IllegalArgumentException("JSON: expected " + c + " at " + i));
	i++;
    }

    private String str() {
	expect('"');
	StringBuilder b = new StringBuilder();
	while(true) {
	    char c = s.charAt(i++);
	    if(c == '"')
		return(b.toString());
	    if(c != '\\') {
		b.append(c);
		continue;
	    }
	    char e = s.charAt(i++);
	    switch(e) {
	    case 'n': b.append('\n'); break;
	    case 't': b.append('\t'); break;
	    case 'r': b.append('\r'); break;
	    case 'b': b.append('\b'); break;
	    case 'f': b.append('\f'); break;
	    case 'u': b.append((char)Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
	    default: b.append(e);
	    }
	}
    }

    public static String write(Object v) {
	StringBuilder b = new StringBuilder();
	write(b, v);
	return(b.toString());
    }

    @SuppressWarnings("unchecked")
    private static void write(StringBuilder b, Object v) {
	if(v == null) {
	    b.append("null");
	} else if(v instanceof String) {
	    quote(b, (String)v);
	} else if((v instanceof Number) || (v instanceof Boolean)) {
	    if((v instanceof Double) && (((Double)v) == Math.floor((Double)v)) && !Double.isInfinite((Double)v))
		b.append(((Double)v).longValue());
	    else
		b.append(v);
	} else if(v instanceof Map) {
	    b.append('{');
	    boolean first = true;
	    for(Map.Entry<String, Object> e : ((Map<String, Object>)v).entrySet()) {
		if(!first) b.append(',');
		first = false;
		quote(b, e.getKey());
		b.append(':');
		write(b, e.getValue());
	    }
	    b.append('}');
	} else if(v instanceof Collection) {
	    b.append('[');
	    boolean first = true;
	    for(Object o : (Collection<Object>)v) {
		if(!first) b.append(',');
		first = false;
		write(b, o);
	    }
	    b.append(']');
	} else {
	    quote(b, v.toString());
	}
    }

    private static void quote(StringBuilder b, String s) {
	b.append('"');
	for(int i = 0; i < s.length(); i++) {
	    char c = s.charAt(i);
	    switch(c) {
	    case '"': b.append("\\\""); break;
	    case '\\': b.append("\\\\"); break;
	    case '\n': b.append("\\n"); break;
	    case '\r': b.append("\\r"); break;
	    case '\t': b.append("\\t"); break;
	    default:
		if(c < 0x20)
		    b.append(String.format("\\u%04x", (int)c));
		else
		    b.append(c);
	    }
	}
	b.append('"');
    }

    /* Helpers for reading parsed values. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> obj(Object o) {return((o instanceof Map) ? (Map<String, Object>)o : Collections.emptyMap());}
    public static String str(Object o) {return((o == null) ? null : o.toString());}
    public static Map<String, Object> map(Object... kv) {
	Map<String, Object> m = new LinkedHashMap<>();
	for(int i = 0; i < kv.length; i += 2)
	    m.put((String)kv[i], kv[i + 1]);
	return(m);
    }
}
