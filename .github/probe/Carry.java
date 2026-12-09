import dev.sieve.cli.snapshot.CarryOver;
import dev.sieve.cli.snapshot.FetchedSource;
import dev.sieve.core.model.ListSource;
import java.time.*;
import java.util.*;
public class Carry {
    public static void main(String[] a) {
        List<FetchedSource> failed = new ArrayList<>();
        for (ListSource s : ListSource.values()) {
            if (s == ListSource.WIKIDATA_PEP || s == ListSource.US_HHS_LEIE) continue;
            failed.add(new FetchedSource(s, FetchedSource.Status.FAILED, List.of(), Optional.empty(), Duration.ZERO, Optional.of("probe")));
        }
        for (FetchedSource f : CarryOver.from("https://sieveaml.org/data").apply(failed, Instant.now())) {
            System.out.println(f.source() + " " + f.status() + " " + f.entities().size() + " " + f.staleSince().orElse(null));
        }
    }
}
