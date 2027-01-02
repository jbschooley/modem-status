package tech.bitzero.modemstatus;

import java.util.Map;

/** Run: javac -d /tmp/hfptest android/src/tech/bitzero/modemstatus/HfpParser.java android/test/HfpParserTest.java && java -cp /tmp/hfptest tech.bitzero.modemstatus.HfpParserTest */
public final class HfpParserTest {
    public static void main(String[] a) {
        // Captured from an iPhone on iOS 27.
        String names = "\r\n+CIND: (\"service\",(0-1)),(\"call\",(0-1)),(\"callsetup\",(0-3)),(\"battchg\",(0-5)),(\"signal\",(0-5)),(\"roam\",(0-1)),(\"callheld\",(0-2))\r\n\r\nOK\r\n";
        Map<String, Integer> m = HfpParser.indicators(names, "\r\n+CIND: 1,0,0,3,2,0,0\r\n\r\nOK\r\n");
        check(m.get("signal") == 2 && m.get("service") == 1 && m.get("battchg") == 3 && m.size() == 7);
        // An unsolicited change can arrive ahead of the reply.
        check(HfpParser.indicators(names, "\r\n+CIEV: 5,3\r\n\r\n+CIND: 1,0,0,3,3,0,0\r\n\r\nOK\r\n").get("signal") == 3);
        check(HfpParser.indicators(names, "\r\nERROR\r\n").isEmpty());
        check("AT&T".equals(HfpParser.operator("\r\n+COPS: 0,0,\"AT&T\"\r\n\r\nOK\r\n")));
        check(HfpParser.operator("\r\n+COPS: 0\r\n\r\nOK\r\n") == null);
        check(HfpParser.isFinal("\r\n+CIND: 1\r\n\r\nOK\r\n") && !HfpParser.isFinal("\r\n+CIND: 1\r\n"));
        System.out.println("HfpParserTest OK");
    }

    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
}
