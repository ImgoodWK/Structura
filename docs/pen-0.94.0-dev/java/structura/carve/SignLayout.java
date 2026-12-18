package structura.carve;

/** Layout coordinates start at the selected first corner, in construction order. */
public final class SignLayout {
    private SignLayout() {}

    public static char[] compose(String text, int width, int height, int flow, int align) {
        if (width < 1 || height < 1 || width > 64 || height > 64 || width*height>64) return null;
        int span=flow==2?height:width, lines=flow==2?width:height;
        String[] source=text.split("\\|",-1);
        if (source.length>lines) return null;
        char[] result=new char[width*height];
        boolean repeat=source.length==1 && text.contains("#");
        for (int i=0; i<(repeat?lines:source.length); i++) {
            String input = source[repeat?0:i];
            StringBuilder value=new StringBuilder();
            for (int j=0;j<input.length();) {
                if (input.charAt(j)!='#') { value.append(input.charAt(j++)); continue; }
                int start=j;
                while (j<input.length() && input.charAt(j)=='#') j++;
                String digits=Integer.toString(i+1);
                for (int pad=digits.length();pad<j-start;pad++) value.append('0');
                value.append(digits);
            }
            if (value.length()>span) return null;
            int offset=(span-value.length())*align/2;
            for (int j=0;j<value.length();j++) {
                int k=flow==2 ? (offset+j)*width+i : i*width+offset+j;
                result[k]=value.charAt(j);
            }
        }
        return result;
    }
}
